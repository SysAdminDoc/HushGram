/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.openedlink

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.mediaIdBridge
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

/** The extension's record of the post or reel a link just opened. */
internal const val OPENED_LINK = "$EXTENSION_PACKAGE/misc/OpenedLink;"

/** Called first thing in the URL launcher's onCreate with the launcher. */
internal const val LINK_LAUNCHED = "$OPENED_LINK->launched(Landroid/app/Activity;)V"

/** Handed whether a clips_home link opens its reel on the Reels tab, with the link, and answers it. */
internal const val LINK_IN_TAB = "$OPENED_LINK->inTab(ILandroid/net/Uri;)I"

/** The activity a web link to Instagram opens, by its manifest name, which Redex keeps. */
internal const val URL_LAUNCHER = "Lcom/instagram/url/UrlHandlerLauncherActivity;"

/** The query a clips_home link's handler reads to tell whether its reel opens on the Reels tab. */
internal const val OPEN_IN_TAB = "open_in_tab"

private const val BOOLEAN_QUERY = "Landroid/net/Uri;->getBooleanQueryParameter(Ljava/lang/String;Z)Z"

private const val PART = "Opened links"

private fun refuse(detail: String): Nothing = throw PatchException("$PART: $detail")

/**
 * Lets the filters leave in the post or reel a link just opened, for every patch that filters a
 * place a link lands on: the Reels tab's filters and Home's. Each depends on it, so it goes in once
 * whichever of them run. It writes InstagramMedia.mediaId, has the URL launcher hand its link to
 * the extension, and hands the extension a clips_home link's open_in_tab answer, so Hide the Reels
 * tab doesn't lose a link's reel with the tab. A part it can't find leaves a warning, and the
 * patches depending on it still go in.
 */
internal val openedLinkPatch = bytecodePatch {
    dependsOn(instagramExtensionPatch)

    execute {
        try {
            mediaIdBridge(PART)()
        } catch (refusal: PatchException) {
            patchLog.warning("${refusal.message}. The filters take out a link's post as any other.")
            return@execute
        }
        try {
            hookLinkLauncher(findLinkLauncher())
        } catch (refusal: PatchException) {
            patchLog.warning("${refusal.message}. The filters take out a web link's post as any other.")
        }
        try {
            hookLinkTabRead(findLinkTabRead())
        } catch (refusal: PatchException) {
            patchLog.warning("${refusal.message}. A reel link opens on the Reels tab, even one a switch sends to Home.")
        }
    }
}

/**
 * The URL launcher's onCreate(Bundle), which the hook goes first in. Fails when the launcher or the
 * one method is missing, or something jumps back to its start, which would run the hook again.
 */
internal fun BytecodePatchContext.findLinkLauncher(): Method {
    val launcher = classDefByOrNull(URL_LAUNCHER) ?: refuse("$URL_LAUNCHER isn't in this build")
    val creates = launcher.methods.filter {
        it.name == "onCreate" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Landroid/os/Bundle;") &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
    }
    val create = creates.singleOrNull() ?: refuse("$URL_LAUNCHER has ${creates.size} onCreate(Bundle) methods with code, not one")
    if (0 in create.jumpTargets()) refuse("$URL_LAUNCHER->onCreate jumps back to its start")
    return create
}

/** Puts the [LINK_LAUNCHED] call first in [create], reading only this, so nothing of Instagram's changes. */
internal fun BytecodePatchContext.hookLinkLauncher(create: Method) {
    mutable(create).addInstructions(0, "invoke-static/range { p0 .. p0 }, $LINK_LAUNCHED")
}

/**
 * Where a clips_home link's handler reads open_in_tab: the call's [method], the instruction past the
 * move-result keeping the answer ([hookAt]), the answer's register and the link's.
 */
internal class LinkTabRead(val method: Method, val hookAt: Int, val answer: Int, val link: Int)

/**
 * Finds the one getBooleanQueryParameter call handed [OPEN_IN_TAB] as its key, in a method that
 * loads the key itself or asks a string pool for it, as 460's clips_home handler does
 * (`LX/0QjI;->Gon` on 386614099). The hook goes right after the move-result keeping the answer, so
 * the answer and the link have to be in registers a four-bit call takes, and nothing may jump there.
 */
internal fun BytecodePatchContext.findLinkTabRead(): LinkTabRead {
    val reads = classesLoadingString(OPEN_IN_TAB).flatMap { holder ->
        holder.methods.filter { loadsString(it, OPEN_IN_TAB) }.flatMap { method -> openInTabReads(method).map { method to it } }
    }
    val (method, at) = reads.singleOrNull() ?: refuse("expected one read of $OPEN_IN_TAB, found ${reads.size}")
    val code = method.implementation!!.instructions.toList()
    val call = code[at] as FiveRegisterInstruction
    val kept = code.getOrNull(at + 1)
    if (kept?.opcode != Opcode.MOVE_RESULT) refuse("${method.definingClass}->${method.name} doesn't keep its $OPEN_IN_TAB answer")
    val answer = (kept as OneRegisterInstruction).registerA
    val link = call.registerC
    if (answer > 15 || link > 15 || answer == link) {
        refuse("${method.definingClass}->${method.name} keeps the $OPEN_IN_TAB answer in v$answer and the link in v$link")
    }
    val hookAt = at + 2
    if (hookAt >= code.size || hookAt in method.jumpTargets()) {
        refuse("${method.definingClass}->${method.name} jumps to its $OPEN_IN_TAB answer's next instruction")
    }
    return LinkTabRead(method, hookAt, answer, link)
}

/** Hands [read]'s answer and link to [LINK_IN_TAB], whose answer takes its place. */
internal fun BytecodePatchContext.hookLinkTabRead(read: LinkTabRead) {
    mutable(read.method).addInstructions(
        read.hookAt,
        """
            invoke-static { v${read.answer}, v${read.link} }, $LINK_IN_TAB
            move-result v${read.answer}
        """,
    )
}

/** The indices of [method]'s getBooleanQueryParameter calls whose key is [OPEN_IN_TAB]. */
private fun BytecodePatchContext.openInTabReads(method: Method): List<Int> {
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    return code.indices.filter { at ->
        code[at].opcode == Opcode.INVOKE_VIRTUAL && (code[at] as ReferenceInstruction).reference.toString() == BOOLEAN_QUERY &&
            keyAt(code, at) == OPEN_IN_TAB
    }
}

/**
 * The string the call at [at] hands as its key: what the last write of the key's register, a few
 * instructions back, loads, a const-string or a pool's answer. Null for anything else.
 */
private fun BytecodePatchContext.keyAt(code: List<Instruction>, at: Int): String? {
    val key = (code[at] as FiveRegisterInstruction).registerD
    for (back in at - 1 downTo maxOf(0, at - 4)) {
        val step = code[back]
        val written = (step as? OneRegisterInstruction)?.registerA ?: continue
        if (!step.opcode.setsRegister()) continue
        if (step.opcode.setsWideRegister() && written + 1 == key) return null
        if (written != key) continue
        return when (step.opcode) {
            Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> stringLoadedAt(code, back)
            Opcode.MOVE_RESULT_OBJECT -> if (back > 0) stringLoadedAt(code, back - 1) else null
            else -> null
        }
    }
    return null
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}
