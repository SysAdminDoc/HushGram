/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.flags.FlagRead
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The extension's side of A story ring opens the story (#823). */
internal const val RING_TAP = "$EXTENSION_PACKAGE/download/ProfileRingTap;"
internal const val RING_TAP_HOOK = "$RING_TAP->storyFirst(I)Z"
internal const val RING_TAP_LOADED_HOOK = "$RING_TAP->nothingLoaded(I)Z"

private const val SESSION = "Lcom/instagram/common/session/UserSession;"

/** How far past the flag's read the tap looks the story up: 457 has the one-time tip's check between. */
private const val STORED_WITHIN = 16

/**
 * The server flag the profile picture's tap reads before it looks for the account's story in
 * Instagram's own store of stories, when the header's state says to show the picture. Off, a tap
 * on a ringed picture opens the picture until the header has the story. 0x81172b00007a9f on 456.1.
 */
// 458 moved it from 457's 0x81170500007b6a.
internal const val STORY_FIRST_FLAG = 0x8116c700007c7dL

/** What the tap logs, which names the method on every 456 and 457 build. */
internal const val TAP_PICTURE = "tap_profile_pic"
internal const val PROFILE_HEADER = "user_profile_header"

private const val RING_PATCH = "$PROFILE_PICTURE_PATCH: A story ring opens the story"

/**
 * Finds the profile picture tap's one read of [STORY_FIRST_FLAG], or null, after the patch log says
 * why, so the rest of Save profile picture goes in without it. The read is the flag's only read in
 * the method loading both [TAP_PICTURE] and [PROFILE_HEADER].
 */
internal fun BytecodePatchContext.findRingTap(): FlagRead? {
    fun skip(why: String): FlagRead? {
        patchLog.warning("$RING_PATCH: $why. The patch goes in without it.")
        return null
    }
    classDefByOrNull(RING_TAP) ?: throw PatchException("$RING_PATCH: the extension has no $RING_TAP")
    val reads = try {
        findFlagReads(RING_PATCH, listOf(STORY_FIRST_FLAG))
    } catch (changed: PatchException) {
        return skip(changed.message ?: "the flag's read changed")
    }
    val inTap = reads.filter { read ->
        val method = classDefBy(read.type).methods.single {
            it.name == read.name && it.returnType == read.returnType &&
                it.parameterTypes.map(CharSequence::toString) == read.parameters
        }
        loadsString(method, TAP_PICTURE) && loadsString(method, PROFILE_HEADER)
    }
    return when (inTap.size) {
        1 -> inTap.single()
        0 -> skip("no profile picture tap reads ${STORY_FIRST_FLAG.toString(16)}")
        else -> skip("${inTap.size} profile picture taps read ${STORY_FIRST_FLAG.toString(16)}")
    }
}

/** Passes the tap's read of the flag through [RING_TAP_HOOK], which answers yes while the switch is on. */
internal fun BytecodePatchContext.applyRingTap(read: FlagRead) = answerFlagReads(listOf(read), RING_TAP_HOOK)

/** The tap's ask whether the story it found in the store has nothing loaded: that answer's move-result and register. */
internal class StoredStoryCheck(val moveResult: Int, val register: Int)

/**
 * Finds, after the tap's [read] of the flag, its one look in Instagram's store for the account's
 * story and the ask that follows (#823): a call taking only a String and answering an object, a null
 * test of that object, then a call on it taking only the session and answering a boolean, tested
 * right away. On 386314341 that's 04ol.A0S and 04ot.A1d, which says yes for a story with none of its
 * stories loaded, all the store holds for an account you don't follow. Null, after the patch log
 * says why, so the flag's answer still goes in.
 */
internal fun BytecodePatchContext.findStoredStoryCheck(read: FlagRead): StoredStoryCheck? {
    val method = classDefBy(read.type).methods.single { it.isRead(read) }
    val code = method.implementation?.instructions?.toList().orEmpty()
    val last = minOf(code.size - 6, read.moveResult + STORED_WITHIN)
    val found = (read.moveResult + 1..last).mapNotNull { at -> code.storedStoryCheckAt(at) }
    return found.singleOrNull() ?: run {
        patchLog.warning("$RING_PATCH: ${found.size} looks for a stored story after the flag, not one. Unloaded stories still open the picture.")
        null
    }
}

/** Passes the tap's [check] through [RING_TAP_LOADED_HOOK], which answers no while the switch is on. Before [applyRingTap]: it sits later in the tap. */
internal fun BytecodePatchContext.applyStoredStoryCheck(read: FlagRead, check: StoredStoryCheck) {
    mutableClassDefBy(read.type).methods.single { it.isRead(read) }.addInstructions(
        check.moveResult + 1,
        """
            invoke-static/range { v${check.register} .. v${check.register} }, $RING_TAP_LOADED_HOOK
            move-result v${check.register}
        """,
    )
}

private fun Method.isRead(read: FlagRead) =
    name == read.name && returnType == read.returnType && parameterTypes.map(CharSequence::toString) == read.parameters

private fun Instruction.calls(): MethodReference? =
    if (opcode == Opcode.INVOKE_VIRTUAL) (this as ReferenceInstruction).reference as? MethodReference else null

private fun List<Instruction>.storedStoryCheckAt(at: Int): StoredStoryCheck? {
    val lookup = this[at].calls() ?: return null
    if (lookup.parameterTypes.map(CharSequence::toString) != listOf("Ljava/lang/String;") || !lookup.returnType.startsWith("L")) return null
    if (this[at + 1].opcode != Opcode.MOVE_RESULT_OBJECT) return null
    val story = (this[at + 1] as OneRegisterInstruction).registerA
    if (this[at + 2].opcode != Opcode.IF_EQZ || (this[at + 2] as OneRegisterInstruction).registerA != story) return null
    val ask = this[at + 3].calls() ?: return null
    if (ask.definingClass != lookup.returnType || ask.returnType != "Z" || ask.parameterTypes.map(CharSequence::toString) != listOf(SESSION)) return null
    if ((this[at + 3] as FiveRegisterInstruction).registerC != story || this[at + 4].opcode != Opcode.MOVE_RESULT) return null
    val answer = (this[at + 4] as OneRegisterInstruction).registerA
    val test = this[at + 5]
    if (test.opcode != Opcode.IF_NEZ && test.opcode != Opcode.IF_EQZ) return null
    return StoredStoryCheck(at + 4, answer).takeIf { (test as OneRegisterInstruction).registerA == answer }
}
