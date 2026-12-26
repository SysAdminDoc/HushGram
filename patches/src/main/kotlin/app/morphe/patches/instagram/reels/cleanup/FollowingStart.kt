/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Clean up Reels"

/**
 * The name of Instagram's own note that Following was the last lane picked on the Reels tab. The
 * lane switch writes it, and one static check reads it back when the server flag behind it is on.
 */
internal const val FOLLOWING_PICKED = "is_following_selected"

/** The reason the lane switch gives the viewer as it reloads the reels for the lane picked. */
internal const val LANE_SWITCH = "content_lane_switch"

internal const val FOLLOWING_START_HOOK = "$EXTENSION_PACKAGE/reels/ReelsFollowingStart;->following(I)Z"
internal const val LANE_PICKED_HOOK = "$EXTENSION_PACKAGE/reels/ReelsFollowingStart;->lane(Ljava/lang/Object;)V"

private const val SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * Where Start Reels on Following goes (#1055). [start] builds the Reels tab, and at [answerAt] takes
 * Instagram's answer to whether Following was the last lane picked into [answer]: yes builds the tab
 * on the Following lane's own source, the way tapping Following loads it. [switch] is the lane switch
 * a tap on a lane runs, its lane in parameter register [laneParameter].
 */
internal class FollowingStartSites(
    val start: Method,
    val answerAt: Int,
    val answer: Int,
    val switch: Method,
    val laneParameter: Int,
)

/**
 * Finds both places before anything changes, or logs a note and gives null so the rest of the patch goes
 * in without Start Reels on Following.
 */
internal fun BytecodePatchContext.findFollowingStartWhereItFits(): FollowingStartSites? = try {
    findFollowingStart()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. Clean up Reels goes in without Start Reels on Following.")
    null
}

/**
 * The check is the one static boolean taking the session that loads [FOLLOWING_PICKED]. The tab is
 * built by the one caller that branches on its answer straight into a read of a [CLIPS_VIEWER_SOURCE]
 * constant, the source the tab opens on when the answer is yes, and answers what it built. On 459 the
 * Reels tab's onResume branches the same way, only to compare that constant with itself, and answers
 * nothing, so it doesn't count. Some builds ask the check through a
 * static boolean of their own taking the session (`LX/0AIA;->A01` on 386314286, which asks a server
 * flag first), and there the tab takes that one's answer. The lane switch is the static void method
 * loading both [LANE_SWITCH] and [FOLLOWING_PICKED], and its lane is the parameter whose class answers
 * a lane's source for the session.
 */
internal fun BytecodePatchContext.findFollowingStart(): FollowingStartSites {
    val checks = classesLoadingString(FOLLOWING_PICKED).flatMap { it.methods }.filter { method ->
        method.isSessionCheck() && loadsString(method, FOLLOWING_PICKED)
    }
    val check = checks.singleOrNull()
        ?: throw PatchException("$PATCH: expected one check of whether Following was the last lane picked, found ${checks.size}")
    val wrappers = callersOf(check).map { it.first }.filter { it.isSessionCheck() }.distinct()
    val starts = (listOf(check) + wrappers).flatMap { asked ->
        callersOf(asked).filter { (method, _) -> method.returnType.startsWith("L") }
            .mapNotNull { (method, at) -> followingAnswer(method.stockCode(), at)?.let { method to it } }
    }.distinct()
    val (start, answerAt) = starts.singleOrNull()
        ?: throw PatchException("$PATCH: expected one Reels tab opening on Following's source when Following was picked, found ${starts.size}")
    val answer = (start.readOnly().implementation!!.instructions.elementAt(answerAt) as OneRegisterInstruction).registerA

    val switches = classesLoadingString(LANE_SWITCH).flatMap { it.methods }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            loadsString(method, LANE_SWITCH) && loadsString(method, FOLLOWING_PICKED)
    }
    val switch = switches.singleOrNull()
        ?: throw PatchException("$PATCH: expected one lane switch on the Reels tab, found ${switches.size}")
    return FollowingStartSites(start, answerAt, answer, switch, laneParameter(switch))
}

/** Whether [this] is a static boolean taking only the session. */
private fun Method.isSessionCheck(): Boolean = AccessFlags.STATIC.isSet(accessFlags) && returnType == "Z" &&
    parameterTypes.map(Any::toString) == listOf(SESSION)

/** Every call to the session check [check]: the calling method and the call's index in it. */
private fun BytecodePatchContext.callersOf(check: Method): List<Pair<Method, Int>> =
    classesCalling(check.definingClass, check.name, listOf(SESSION), "Z").flatMap { it.methods }.flatMap { method ->
        val code = method.stockCode()
        code.indices.filter { code[it].callsCheck(check) }.map { method to it }
    }

private fun Method.stockCode(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

/** Whether [this] calls [method]. */
private fun Instruction.callsCheck(method: Method): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return called.definingClass == method.definingClass && called.name == method.name &&
        called.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) && called.returnType == method.returnType
}

/**
 * The index of the move-result taking the check's answer at [call], when the answer is tested right
 * away and its yes reads a viewer source constant, or null.
 */
private fun followingAnswer(code: List<Instruction>, call: Int): Int? {
    val result = code.getOrNull(call + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT } ?: return null
    val answer = (result as OneRegisterInstruction).registerA
    val test = code.getOrNull(call + 2)?.takeIf { it.opcode == Opcode.IF_EQZ } ?: return null
    if ((test as OneRegisterInstruction).registerA != answer) return null
    val read = code.getOrNull(call + 3)?.takeIf { it.opcode == Opcode.SGET_OBJECT } ?: return null
    val field = (read as ReferenceInstruction).reference as? FieldReference ?: return null
    return if (field.definingClass == CLIPS_VIEWER_SOURCE && field.type == CLIPS_VIEWER_SOURCE) call + 1 else null
}

/**
 * The parameter register holding [switch]'s lane: the one parameter whose class the switch asks for
 * a lane's source, an instance method taking the session and answering a [CLIPS_VIEWER_SOURCE].
 */
private fun laneParameter(switch: Method): Int {
    val code = switch.readOnly().implementation!!.instructions
    val laneTypes = code.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL && instruction.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return@mapNotNull null
        val called = (instruction as ReferenceInstruction).reference as? MethodReference ?: return@mapNotNull null
        called.definingClass.takeIf {
            called.returnType == CLIPS_VIEWER_SOURCE && called.parameterTypes.map(Any::toString) == listOf(SESSION)
        }
    }.toSet()
    val types = switch.parameterTypes.map(Any::toString)
    val lane = laneTypes.singleOrNull()?.takeIf { type -> types.count { it == type } == 1 }
        ?: throw PatchException("$PATCH: expected the lane switch to take one lane, found ${laneTypes.size} lane classes")
    // A static method's parameters start at p0; a long or a double takes two registers.
    return types.take(types.indexOf(lane)).sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt()
}

/**
 * Hands the check's answer to the extension right after the tab takes it, so the tab opens on
 * Following when the extension says yes, and the lane switch's lane to the extension first, so it
 * learns Following is one this account is offered.
 */
internal fun BytecodePatchContext.startOnFollowing(sites: FollowingStartSites) {
    val start = laneMethod(sites.start)
    if (sites.answerAt + 1 in start.jumpTargets()) {
        throw PatchException("$PATCH: something jumps into ${sites.start.definingClass}->${sites.start.name} where Following's start goes")
    }
    val switch = laneMethod(sites.switch)
    if (0 in switch.jumpTargets()) {
        throw PatchException("$PATCH: something jumps to the start of ${sites.switch.definingClass}->${sites.switch.name}")
    }
    start.addInstructions(
        sites.answerAt + 1,
        """
            invoke-static/range { v${sites.answer} .. v${sites.answer} }, $FOLLOWING_START_HOOK
            move-result v${sites.answer}
        """,
    )
    switch.addInstructions(
        0,
        """
            invoke-static/range { p${sites.laneParameter} .. p${sites.laneParameter} }, $LANE_PICKED_HOOK
        """,
    )
}

private fun BytecodePatchContext.laneMethod(found: Method) = mutableClassDefBy(found.definingClass).methods.single {
    it.name == found.name && it.parameterTypes.map(Any::toString) == found.parameterTypes.map(Any::toString) &&
        it.returnType == found.returnType
}
