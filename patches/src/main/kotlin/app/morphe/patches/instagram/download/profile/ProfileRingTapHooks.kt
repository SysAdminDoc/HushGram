/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.flags.FlagRead
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

/** The extension's side of A story ring opens the story (#823). */
internal const val RING_TAP = "$EXTENSION_PACKAGE/download/ProfileRingTap;"
internal const val RING_TAP_HOOK = "$RING_TAP->storyFirst(I)Z"
internal const val RING_TAP_LOADED_HOOK = "$RING_TAP->nothingLoaded(I)Z"
internal const val RING_TAP_LIVE_HOOK = "$RING_TAP->liveRing(Ljava/lang/Integer;Ljava/lang/Integer;)Ljava/lang/Integer;"
internal const val RING_TAP_LOOK_FOR_LIVE_HOOK = "$RING_TAP->lookForLive()Z"

private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val INTEGER = "Ljava/lang/Integer;"

/** How far past the flag's read the tap looks the story up: 457 has the one-time tip's check between. */
private const val STORED_WITHIN = 16

/** How far before the flag's load the tap tests the ring's state: 4 on 457's 386314341. */
private const val STATE_WITHIN = 12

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

/** The tap's ask whether the story it found in the store has nothing loaded: that answer's move-result and register, and the store's look at [lookup]. */
internal class StoredStoryCheck(val moveResult: Int, val register: Int, val lookup: Int)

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
    return StoredStoryCheck(at + 4, answer, at).takeIf { (test as OneRegisterInstruction).registerA == answer }
}

/**
 * The tap's test of the ring's state against LIVE (#823): the [test] (an if-eq to the picture) of
 * the ring's state on [state] against LIVE, which a sget-object just put on [live].
 */
internal class LiveRingCheck(val test: Int, val state: Int, val live: Int)

/**
 * Finds, in the [STATE_WITHIN] instructions before the tap's load of the flag, its one test of the
 * ring's state against LIVE: a sget-object of an Integer the field's class sets from
 * Integer.valueOf(0) (the state LIVE's ring is drawn with), then an if-eq of the state on it, to
 * where a no from the flag goes too. Instagram skips the look in its store for a live ring, so a
 * tap before the header has the live opens the picture. Null, after the patch log says why.
 */
internal fun BytecodePatchContext.findLiveRingCheck(read: FlagRead): LiveRingCheck? {
    fun skip(why: String): LiveRingCheck? {
        patchLog.warning("$RING_PATCH: $why. A live ring still opens the picture before the profile loads.")
        return null
    }
    val code = classDefBy(read.type).methods.single { it.isRead(read) }.implementation?.instructions?.toList().orEmpty()
    val load = (read.moveResult downTo maxOf(0, read.moveResult - 4)).firstOrNull { at ->
        code[at].opcode == Opcode.CONST_WIDE && (code[at] as WideLiteralInstruction).wideLiteral == read.flag
    } ?: return skip("no load of the flag before its read")
    val picture = targetOf(code, read.moveResult + 1) ?: return skip("the flag's test lands nowhere")
    val found = (maxOf(0, load - STATE_WITHIN) until load - 1).mapNotNull { at ->
        val live = code[at].takeIf { it.opcode == Opcode.SGET_OBJECT } ?: return@mapNotNull null
        val field = (live as ReferenceInstruction).reference as FieldReference
        val test = code[at + 1].takeIf { it.opcode == Opcode.IF_EQ } as? TwoRegisterInstruction ?: return@mapNotNull null
        val register = (live as OneRegisterInstruction).registerA
        val state = when (register) {
            test.registerA -> test.registerB
            test.registerB -> test.registerA
            else -> return@mapNotNull null
        }
        if (field.type != INTEGER || state == register || targetOf(code, at + 1) != picture || !holdsZero(field)) return@mapNotNull null
        LiveRingCheck(at + 1, state, register)
    }
    return found.singleOrNull() ?: skip("${found.size} tests of the ring for LIVE before the flag, not one")
}

/** Hands the ring's state and LIVE to [RING_TAP_LIVE_HOOK] right before the [check]'s test, which lets a live ring through while the switch is on. */
internal fun BytecodePatchContext.applyLiveRingCheck(read: FlagRead, check: LiveRingCheck) {
    mutableClassDefBy(read.type).methods.single { it.isRead(read) }.addInstructionsAtControlFlowLabel(
        check.test,
        """
            invoke-static { v${check.state}, v${check.live} }, $RING_TAP_LIVE_HOOK
            move-result-object v${check.live}
        """,
    )
}

/**
 * The tap's null test of the story it looked up in the store, at [test] on [reel], with what a
 * second look needs: the session on [session], the account's id on [id], the store's [getter] and
 * the store's [finder] of an account's live.
 */
internal class LiveFallback(val test: Int, val reel: Int, val id: Int, val session: Int, val getter: MethodReference, val finder: MethodReference)

/**
 * Finds, around the tap's look in the store from [check], what a second look for the account's live
 * needs (#823): the store comes from a static call taking only the session, the look takes the
 * account's id, and the store's one other method taking only a String and answering the same story
 * type goes through the store's stories for the newest live of that account (it reads Map.values,
 * compares with String.equals and picks by cmp-long). That's 04ok.A07, 04ol.A0S and 04ol.A0R on
 * 457's 386314341. A live is held under its broadcast, not the account, so the look by id misses it.
 * Null, after the patch log says why.
 */
internal fun BytecodePatchContext.findLiveFallback(read: FlagRead, check: StoredStoryCheck): LiveFallback? {
    fun skip(why: String): LiveFallback? {
        patchLog.warning("$RING_PATCH: $why. A live ring still opens the picture when the store has no story.")
        return null
    }
    val code = classDefBy(read.type).methods.single { it.isRead(read) }.implementation?.instructions?.toList().orEmpty()
    val at = check.lookup
    if (at < 2) return skip("the look in the store comes first")
    val lookup = code[at] as FiveRegisterInstruction
    val looked = lookup.calls() ?: return skip("the look in the store isn't a call")
    val store = lookup.registerC
    val id = lookup.registerD
    if (code[at - 1].opcode != Opcode.MOVE_RESULT_OBJECT || (code[at - 1] as OneRegisterInstruction).registerA != store) return skip("the store isn't fetched right before the look")
    val fetch = code[at - 2]
    val getter = ((fetch as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
        fetch.opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) && it.returnType == looked.definingClass &&
            it.parameterTypes.map(CharSequence::toString) == listOf(SESSION)
    } ?: return skip("the store doesn't come from the session")
    val session = when (fetch) {
        is FiveRegisterInstruction -> fetch.registerC
        is RegisterRangeInstruction -> fetch.startRegister
        else -> return skip("the store's fetch has no register")
    }
    val reel = (code[at + 1] as OneRegisterInstruction).registerA
    if (reel > 15 || id > 15 || id == reel || session == reel) return skip("the look's registers don't leave room for a second look")
    val finders = classDefBy(looked.definingClass).methods.filter { method ->
        method.name != looked.name && method.returnType == looked.returnType && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;") && method.findsLive()
    }
    val finder = finders.singleOrNull() ?: return skip("${finders.size} finders of a live in the store, not one")
    return LiveFallback(at + 2, reel, id, session, getter, ImmutableMethodReference(finder.definingClass, finder.name, finder.parameterTypes, finder.returnType))
}

/**
 * Before the [fallback]'s null test: when the store has no story and [RING_TAP_LOOK_FOR_LIVE_HOOK]
 * says yes (the switch is on), the store's finder of the account's live takes its turn on the same
 * register, so the tap opens the live, or the picture as before when there's none.
 */
internal fun BytecodePatchContext.applyLiveFallback(read: FlagRead, fallback: LiveFallback) {
    val method = mutableClassDefBy(read.type).methods.single { it.isRead(read) }
    val reel = fallback.reel
    method.addInstructionsWithLabels(
        fallback.test,
        """
            if-nez v$reel, :have
            invoke-static {}, $RING_TAP_LOOK_FOR_LIVE_HOOK
            move-result v$reel
            if-eqz v$reel, :none
            invoke-static/range { v${fallback.session} .. v${fallback.session} }, ${fallback.getter}
            move-result-object v$reel
            invoke-virtual { v$reel, v${fallback.id} }, ${fallback.finder}
            move-result-object v$reel
            goto :have
            :none
            const/4 v$reel, 0x0
        """,
        ExternalLabel("have", method.getInstruction(fallback.test)),
    )
}

/** Whether this store method goes through its stories for an account's live: Map.values, String.equals and a cmp-long. */
private fun Method.findsLive(): Boolean {
    val code = implementation?.instructions?.toList().orEmpty()
    val calls = code.mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref -> "${ref.definingClass}->${ref.name}" } }
    return "Ljava/util/Map;->values" in calls && "Ljava/lang/String;->equals" in calls && code.any { it.opcode == Opcode.CMP_LONG }
}

/** Whether [field]'s class sets it from Integer.valueOf(0) in its static initializer. */
private fun BytecodePatchContext.holdsZero(field: FieldReference): Boolean {
    val code = classDefByOrNull(field.definingClass)?.methods?.firstOrNull { it.name == "<clinit>" }
        ?.implementation?.instructions?.toList() ?: return false
    val put = code.indexOfFirst { instruction ->
        instruction.opcode == Opcode.SPUT_OBJECT && ((instruction as ReferenceInstruction).reference as FieldReference).let {
            it.definingClass == field.definingClass && it.name == field.name && it.type == field.type
        }
    }
    if (put < 3) return false
    val value = (code[put] as OneRegisterInstruction).registerA
    if (code[put - 1].opcode != Opcode.MOVE_RESULT_OBJECT || (code[put - 1] as OneRegisterInstruction).registerA != value) return false
    val boxed = code[put - 2] as? FiveRegisterInstruction ?: return false
    val box = (boxed as ReferenceInstruction).reference as? MethodReference ?: return false
    if (boxed.opcode != Opcode.INVOKE_STATIC || "${box.definingClass}->${box.name}(${box.parameterTypes.joinToString("")})" != "Ljava/lang/Integer;->valueOf(I)") return false
    val zero = code[put - 3] as? NarrowLiteralInstruction ?: return false
    return zero.narrowLiteral == 0 && (zero as OneRegisterInstruction).registerA == boxed.registerC
}

/** The index the branch at [at] lands on. */
private fun targetOf(code: List<Instruction>, at: Int): Int? {
    val offset = code.getOrNull(at) as? OffsetInstruction ?: return null
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    return address.indexOf(address[at] + offset.codeOffset).takeIf { it in code.indices }
}
