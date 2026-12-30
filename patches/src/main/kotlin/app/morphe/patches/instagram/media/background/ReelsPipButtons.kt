/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val REELS_PIP_BUTTONS = "$EXTENSION_PACKAGE/media/ReelsPipButtons;"

/** Asked at the top of the window's settings builder with its activity and Instagram's answer for its own buttons (#873). */
internal const val PIP_WITH_ACTIONS = "$REELS_PIP_BUTTONS->withActions(Landroid/app/Activity;I)Z"

/** Handed the window's list of buttons right before it's set, and answers the list to set. */
internal const val PIP_ACTIONS = "$REELS_PIP_BUTTONS->actions(Ljava/util/List;)Ljava/util/List;"

/** The tag ClipsViewerPipUtil logs a failed picture in picture call under, which its class loads. */
internal const val PIP_UTIL_TAG = "ClipsViewerPipUtil"

/** Asked in the window fragment's onCreate with Instagram's answer for its Previous and Next (#873). */
internal const val PIP_SKIP_BUTTONS = "$REELS_PIP_BUTTONS->skipButtons(I)Z"

/**
 * The server flag ClipsPiPFragment's onCreate reads and keeps in a field
 * that turns on the window's moving between reels and the receiver for its Previous and Next. The
 * settings builder's own answer for setting those buttons is read from it too.
 */
// 460 moved it from 459's 0x810a0600093992.
internal const val PIP_SKIP_FLAG = 0x8109e600093920L

/** The tag ClipsPiPFragment goes into the window under, which its onCreate loads. */
internal const val PIP_FRAGMENT_TAG = "clips_pip_fragment"

/** Asked first in Instagram's KeepWarmReceiver with the broadcast; yes returns before Instagram's code. */
internal const val PIP_SKIPS_WARM_ROUND = "$REELS_PIP_BUTTONS->skipsWarmRound(Landroid/content/Intent;)Z"

/** Instagram's receiver for its keep-warm rounds. A manifest component, so its name stays. */
internal const val KEEP_WARM_RECEIVER = "Lcom/instagram/util/startup/appwarmer/KeepWarmReceiver;"

/** The extra each keep-warm round carries, how long to hold it, which the receiver reads before its hold. */
internal const val KEEP_WARM_TIME = "EXTRA_KEEP_WARM_TIME_MS"

private const val PIP_ACTIVITY = "Landroid/app/Activity;"
private const val PIP_PARAMS = "Landroid/app/PictureInPictureParams;"
private const val PIP_PARAMS_BUILDER = "Landroid/app/PictureInPictureParams\$Builder;"

/**
 * Where the window's buttons go: ClipsViewerPipUtil's settings builder, an (Activity, ..., boolean)
 * method answering the window's PictureInPictureParams, which sets Instagram's buttons only when its
 * boolean, the server flag's answer, says yes. [setActions] is the index of its one setActions call.
 */
internal class ReelsPipButtonSites(val builder: Method, val setActions: Int)

/**
 * Finds the settings builder before anything changes: the one method of a class loading
 * [PIP_UTIL_TAG] that takes an Activity first and a boolean last, answers PictureInPictureParams and
 * calls the params builder's setActions once. Fails naming [patch] when it isn't found once, when
 * the call can be jumped onto, or when the list isn't in a register a plain call can read.
 */
internal fun findReelsPipButtons(patch: String): ReelsPipButtonSites {
    val builders = classesLoadingString(PIP_UTIL_TAG).flatMap { it.methods }.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        method.returnType == PIP_PARAMS && parameters.firstOrNull() == PIP_ACTIVITY && parameters.lastOrNull() == "Z" &&
            method.pipCode().count { it.setsPipActions() } == 1
    }
    val builder = builders.singleOrNull()
        ?: throw PatchException("$patch: expected one picture in picture settings builder setting its buttons, found ${builders.size}")
    val code = builder.implementation!!.instructions.toList()
    val setActions = code.indexOfFirst { it.setsPipActions() }
    if (setActions in builder.jumpTargets()) throw PatchException("$patch: the settings builder can jump onto its setActions")
    val list = (code[setActions] as FiveRegisterInstruction).registerD
    if (list > 255) throw PatchException("$patch: the settings builder's button list is in v$list")
    return ReelsPipButtonSites(builder, setActions)
}

/**
 * Makes the settings builder ask [PIP_WITH_ACTIONS] at its top, with its activity and its boolean,
 * and use the answer as that boolean, so the list of buttons is set whenever a button of ours is
 * on, and hand the list to [PIP_ACTIONS] right before it's set. Nothing holds a local before a
 * method's first instruction, so the first two carry the arguments into a plain call.
 */
internal fun addReelsPipButtons(patch: String, sites: ReelsPipButtonSites) {
    val builder = mutable(sites.builder)
    builder.requireLocals(patch, 2)
    val list = builder.getInstruction<FiveRegisterInstruction>(sites.setActions).registerD
    builder.addInstructions(
        sites.setActions,
        """
            invoke-static/range { v$list .. v$list }, $PIP_ACTIONS
            move-result-object v$list
        """,
    )
    val activity = builder.parameterRegister(0)
    val wanted = builder.parameterRegister(builder.parameterTypes.lastIndex)
    builder.addInstructions(
        0,
        """
            move-object/from16 v0, $activity
            move/from16 v1, $wanted
            invoke-static { v0, v1 }, $PIP_WITH_ACTIONS
            move-result $wanted
        """,
    )
}

/**
 * Where the window's Previous and Next are turned on: ClipsPiPFragment's onCreate, which reads
 * [PIP_SKIP_FLAG] and keeps the answer in a field of its own right away. [flagRead] is the index of
 * the move-result taking the flag's answer.
 */
internal class ReelsPipSkipSites(val create: Method, val flagRead: Int)

/**
 * Finds the fragment's onCreate before anything changes: the one onCreate(Bundle) of a class loading
 * [PIP_SKIP_FLAG] that reads it once and loads [PIP_FRAGMENT_TAG], where the flag's const-wide is
 * followed by the static (..., long) boolean read, its move-result and an iput-boolean of that result
 * into the fragment's own field. Fails naming [patch] when it isn't found once, when the code there
 * isn't that shape, or when something can jump onto the iput-boolean.
 */
internal fun findReelsPipSkips(patch: String): ReelsPipSkipSites {
    val creates = classesLoading(PIP_SKIP_FLAG).flatMap { it.methods }.filter { method ->
        method.name == "onCreate" && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf("Landroid/os/Bundle;") &&
            method.pipCode().count { it.loadsSkipFlag() } == 1 && loadsString(method, PIP_FRAGMENT_TAG)
    }
    val create = creates.singleOrNull()
        ?: throw PatchException("$patch: expected one picture in picture fragment onCreate reading ${PIP_SKIP_FLAG.toString(16)}, found ${creates.size}")
    val code = create.pipCode()
    val load = code.indexOfFirst { it.loadsSkipFlag() }
    val read = (code.getOrNull(load + 1) as? ReferenceInstruction)?.reference as? MethodReference
    val result = code.getOrNull(load + 2)
    val store = code.getOrNull(load + 3)
    val field = (store as? ReferenceInstruction)?.reference as? FieldReference
    val shaped = code.getOrNull(load + 1)?.opcode == Opcode.INVOKE_STATIC && read?.returnType == "Z" &&
        read?.parameterTypes?.lastOrNull()?.toString() == "J" && result?.opcode == Opcode.MOVE_RESULT &&
        store?.opcode == Opcode.IPUT_BOOLEAN && field?.definingClass == create.definingClass &&
        (store as TwoRegisterInstruction).registerA == (result as OneRegisterInstruction).registerA
    if (!shaped) throw PatchException("$patch: the fragment's onCreate doesn't keep the flag's answer right after reading it")
    if (load + 3 in create.jumpTargets()) throw PatchException("$patch: the fragment's onCreate can jump past the flag's answer")
    return ReelsPipSkipSites(create, load + 2)
}

/**
 * Hands the flag's answer in the fragment's onCreate to [PIP_SKIP_BUTTONS] before the fragment keeps
 * it, and keeps the extension's answer instead, in the same register.
 */
internal fun addReelsPipSkips(patch: String, sites: ReelsPipSkipSites) {
    val create = mutable(sites.create)
    val answer = create.getInstruction<OneRegisterInstruction>(sites.flagRead).registerA
    if (answer > 255) throw PatchException("$patch: the fragment keeps the flag's answer in v$answer")
    create.addInstructions(
        sites.flagRead + 1,
        """
            invoke-static/range { v$answer .. v$answer }, $PIP_SKIP_BUTTONS
            move-result v$answer
        """,
    )
}

/**
 * Finds KeepWarmReceiver's onReceive(Context, Intent) before anything changes: the one that reads
 * [KEEP_WARM_TIME] and holds its broadcast open with goAsync, where each keep-warm round is held for
 * about a second while the window shows and a tap on a window button waits behind it. Fails naming
 * [patch] when it isn't that, or when its first instruction can be jumped onto.
 */
internal fun findKeepWarmRound(patch: String): Method {
    val receiver = classDefByOrNull(KEEP_WARM_RECEIVER) ?: throw PatchException("$patch: this Instagram has no $KEEP_WARM_RECEIVER")
    val receive = receiver.methods.singleOrNull { method ->
        method.name == "onReceive" && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;", "Landroid/content/Intent;")
    } ?: throw PatchException("$patch: KeepWarmReceiver has no onReceive(Context, Intent)")
    val holds = receive.pipCode().any { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        instruction.opcode == Opcode.INVOKE_VIRTUAL && call?.name == "goAsync" && call.parameterTypes.isEmpty()
    }
    if (!holds || !loadsString(receive, KEEP_WARM_TIME)) {
        throw PatchException("$patch: KeepWarmReceiver's onReceive no longer holds a round open for $KEEP_WARM_TIME")
    }
    if (0 in receive.jumpTargets()) throw PatchException("$patch: KeepWarmReceiver's onReceive can jump onto its start")
    return receive
}

/**
 * Makes KeepWarmReceiver's onReceive ask [PIP_SKIPS_WARM_ROUND] first with its broadcast and return
 * at once when it says yes, before Instagram's trace marker, so a round arriving while the window is
 * up neither holds the app's broadcasts nor sends the next round.
 */
internal fun skipWarmRoundsInWindow(patch: String, receive: Method) {
    val broadcast = receive.parameterRegister(1)
    mutable(receive).apply {
        requireLocals(patch, 1)
        addAfterLeadingHooks(
            """
                invoke-static/range { $broadcast .. $broadcast }, $PIP_SKIPS_WARM_ROUND
                move-result v0
                if-eqz v0, :start
                return-void
            """,
            guard = true,
        )
    }
}

private fun Instruction.loadsSkipFlag(): Boolean =
    opcode == Opcode.CONST_WIDE && (this as WideLiteralInstruction).wideLiteral == PIP_SKIP_FLAG

private fun Method.pipCode(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun Instruction.setsPipActions(): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL) return false
    val call = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return call.definingClass == PIP_PARAMS_BUILDER && call.name == "setActions" &&
        call.parameterTypes.map(Any::toString) == listOf("Ljava/util/List;")
}
