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
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.liveAcrossInjection
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.flags.FlagRead
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

/** The extension's side of A story ring opens the story (#823). */
internal const val RING_TAP = "$EXTENSION_PACKAGE/download/ProfileRingTap;"
internal const val RING_TAP_HOOK = "$RING_TAP->storyFirst(I)Z"
internal const val RING_TAP_LOADED_HOOK = "$RING_TAP->nothingLoaded(I)Z"
internal const val RING_TAP_LIVE_HOOK = "$RING_TAP->liveRing(Ljava/lang/Integer;Ljava/lang/Integer;)Ljava/lang/Integer;"
internal const val RING_TAP_LOOK_FOR_LIVE_HOOK = "$RING_TAP->lookForLive()Z"
internal const val RING_TAP_COIN_SIDE_HOOK = "$RING_TAP->coinSide(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
internal const val RING_TAP_COIN_BOUND_HOOK = "$RING_TAP->coinBound(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val RING_TAP_COIN_HEADER_HOOK = "$RING_TAP->coinHeader(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

/** The header ring's getter of the account's id, which keeps its name on every 460 build. */
internal const val RING_USER_ID = "getUserId"

/** What Instagram names a ring's state with no story behind it, in that enum's static initializer: NO_REELS and its badge kinds. */
internal const val NO_STORY_STATE = "NO_REELS"

private const val ENUM_CLASS = "Ljava/lang/Enum;"

/** The ring tap's parameters on every 456 and 457 build: a context, the picture's bounds, the view, three of Instagram's own and a callback. */
private val RING_TAP_PARAMETERS = Regex("Landroid/content/Context;Landroid/graphics/RectF;Landroid/view/View;LX/[^;]+;LX/[^;]+;LX/[^;]+;Lkotlin/jvm/functions/Function0;")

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
// 460 moved it from 459's 0x81169000007cfb.
internal const val STORY_FIRST_FLAG = 0x81164a00007cfaL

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
 * the store's [finder] of an account's live. When the look's answer lands on the id's own register,
 * [kept] is a register nothing reads from the look at [lookup] on, which keeps a copy of the id, and
 * [store] still holds the store at the test.
 */
internal class LiveFallback(
    val test: Int,
    val reel: Int,
    val id: Int,
    val session: Int,
    val getter: MethodReference,
    val finder: MethodReference,
    val lookup: Int,
    val store: Int,
    val kept: Int?,
)

/**
 * Finds, around the tap's look in the store from [check], what a second look for the account's live
 * needs (#823): the store comes from a static call taking only the session, the look takes the
 * account's id, and the store's one other method taking only a String and answering the same story
 * type goes through the store's stories for the newest live of that account (it reads Map.values,
 * compares with String.equals and picks by cmp-long). That's 04ok.A07, 04ol.A0S and 04ol.A0R on
 * 457's 386314341, and 04fb.A07, 04fc.A0U and the finder next to it on 458's 386421780. A live is
 * held under its broadcast, not the account, so the look by id misses it. 458 writes the look's
 * answer over the id (`invoke-virtual {v0, v2}`, `move-result-object v2`), so there the id needs a
 * copy from before the look. Null, after the patch log says why.
 */
internal fun BytecodePatchContext.findLiveFallback(read: FlagRead, check: StoredStoryCheck): LiveFallback? {
    fun skip(why: String): LiveFallback? {
        patchLog.warning("$RING_PATCH: $why. A live ring still opens the picture when the store has no story.")
        return null
    }
    val tap = classDefBy(read.type).methods.single { it.isRead(read) }
    val code = tap.implementation?.instructions?.toList().orEmpty()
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
    if (reel > 15 || id > 15 || session == reel) return skip("the look's registers don't leave room for a second look")
    // The copy is written in front of the look and read at the null test, with only the look in between.
    val kept = if (id != reel) {
        null
    } else {
        val live = tap.liveAcrossInjection(at)
        (0 until tap.localRegisterCount()).firstOrNull { it !in live && it != store && it != reel && it != session }
            ?: return skip("the look's answer replaces the account's id, and no register is free to keep a copy")
    }
    val finders = classDefBy(looked.definingClass).methods.filter { method ->
        method.name != looked.name && method.returnType == looked.returnType && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;") && method.findsLive()
    }
    val finder = finders.singleOrNull() ?: return skip("${finders.size} finders of a live in the store, not one")
    return LiveFallback(
        at + 2, reel, id, session, getter,
        ImmutableMethodReference(finder.definingClass, finder.name, finder.parameterTypes, finder.returnType),
        at, store, kept,
    )
}

/**
 * Before the [fallback]'s null test: when the store has no story and [RING_TAP_LOOK_FOR_LIVE_HOOK]
 * says yes (the switch is on), the store's finder of the account's live takes its turn on the same
 * register, so the tap opens the live, or the picture as before when there's none. With a kept copy
 * of the id, the copy is made in front of the look, and the finder is called on the store the look
 * used, with the copy moved onto the answer's register.
 */
internal fun BytecodePatchContext.applyLiveFallback(read: FlagRead, fallback: LiveFallback) {
    val method = mutableClassDefBy(read.type).methods.single { it.isRead(read) }
    val reel = fallback.reel
    val find = if (fallback.kept == null) {
        """
            invoke-static/range { v${fallback.session} .. v${fallback.session} }, ${fallback.getter}
            move-result-object v$reel
            invoke-virtual { v$reel, v${fallback.id} }, ${fallback.finder}
        """
    } else {
        """
            move-object/from16 v$reel, v${fallback.kept}
            invoke-virtual { v${fallback.store}, v$reel }, ${fallback.finder}
        """
    }
    method.addInstructionsWithLabels(
        fallback.test,
        """
            if-nez v$reel, :have
            invoke-static {}, $RING_TAP_LOOK_FOR_LIVE_HOOK
            move-result v$reel
            if-eqz v$reel, :none
            $find
            move-result-object v$reel
            goto :have
            :none
            const/4 v$reel, 0x0
        """,
        ExternalLabel("have", method.getInstruction(fallback.test)),
    )
    // After the test's code, so the test's index still pointed at the stock null test.
    fallback.kept?.let { method.addInstructionsAtControlFlowLabel(fallback.lookup, "move-object/from16 v$it, v${fallback.id}") }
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

/**
 * The tap on a profile picture that turns between the photo and the account's avatar (#823, a fourth
 * time): in [type]'s [name] taking [parameters] and answering [returnType], [test] compares the side showing, on [side],
 * with the photo's side, on [photo], which a sget-object of the side's enum [sideType] just put
 * there. The photo's side goes on to the ring's tap, any other side to the avatar's. The hook goes in
 * at [at], right after that sget-object, through [free], a local nothing reads there: the header's
 * [ring] read off [holder], then that ring's [state], the kind of ring it is.
 */
internal class CoinSideCheck(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val at: Int,
    val test: Int,
    val side: Int,
    val photo: Int,
    val sideType: String,
    val holder: Int,
    val ring: String,
    val state: String,
    val free: Int,
)

/**
 * Finds the tap on the profile picture that turns between the photo and the account's avatar, or
 * null after the patch log says why. 0CVO.A02 on 457's 386314341 reads the side showing off
 * [COIN_FLIP_VIEW] and compares it with the photo's side. Only on the photo's side does it call the
 * ring's tap (0Ooa.EEj, the method [findRingTap] answers in); on the avatar's side it calls the
 * avatar's tap (0Ooa.EB3), which takes the picture and the header's ring (0CZr) and opens the avatar
 * or the picture with no look for the story. That's the static method calling both, or the click
 * itself where R8 wrote that method into its Function0 (0OBL.invoke on 460's 386614099, among other
 * lambdas; 386614098 and 386614100 keep the static), and the ring's
 * state (0CZr.A03, a 0CZO) is the ring's one enum field whose static initializer names
 * [NO_STORY_STATE].
 */
internal fun BytecodePatchContext.findCoinSide(): CoinSideCheck? {
    fun skip(why: String): CoinSideCheck? {
        patchLog.warning("$RING_PATCH: $why. A tap on the avatar side of a turning picture still opens the avatar.")
        return null
    }
    val tap = classDefByOrNull(RING_TAP) ?: throw PatchException("$RING_PATCH: the extension has no $RING_TAP")
    if (tap.methods.none { "$RING_TAP->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == RING_TAP_COIN_SIDE_HOOK }) {
        throw PatchException("$RING_PATCH: the extension has no $RING_TAP_COIN_SIDE_HOOK")
    }
    val view = classDefByOrNull(COIN_FLIP_VIEW) ?: return skip("this build has no $COIN_FLIP_VIEW")
    val sides = view.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && classDefByOrNull(it.type)?.superclass == ENUM_CLASS }
    val found = sides.flatMap { side ->
        classesAccessing(COIN_FLIP_VIEW, side.name, Opcode.IGET_OBJECT).flatMap { it.methods }
            .filter { (AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V") || it.isFunction0Invoke() }
            .mapNotNull { coinSideIn(it, side) }
    }.distinctBy { "${it.type}->${it.name}(${it.parameters.joinToString("")})" }
    return found.singleOrNull() ?: skip("${found.size} taps on a turning picture, not one")
}

private fun Method.isFunction0Invoke() =
    !AccessFlags.STATIC.isSet(accessFlags) && name == "invoke" && parameterTypes.isEmpty() && returnType == "Ljava/lang/Object;"

/** Where [method] compares the [side] showing with the photo's side and sends only the photo's side to the ring's tap, or null. */
private fun BytecodePatchContext.coinSideIn(method: Method, side: Field): CoinSideCheck? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val sites = code.indices.mapNotNull { read ->
        val get = code[read].takeIf { it.opcode == Opcode.IGET_OBJECT } ?: return@mapNotNull null
        val field = (get as ReferenceInstruction).reference as FieldReference
        if (field.definingClass != COIN_FLIP_VIEW || field.name != side.name || field.type != side.type) return@mapNotNull null
        val showing = (get as TwoRegisterInstruction).registerA
        val load = code.getOrNull(read + 1)?.takeIf { it.opcode == Opcode.SGET_OBJECT } ?: return@mapNotNull null
        if (((load as ReferenceInstruction).reference as FieldReference).type != side.type) return@mapNotNull null
        val photo = (load as OneRegisterInstruction).registerA
        val test = (read + 2..minOf(code.size - 1, read + 4)).firstOrNull { code[it].opcode == Opcode.IF_NE || code[it].opcode == Opcode.IF_EQ }
            ?: return@mapNotNull null
        val compared = code[test] as TwoRegisterInstruction
        if (photo == showing || setOf(compared.registerA, compared.registerB) != setOf(showing, photo)) return@mapNotNull null
        if ((read + 2 until test).any { code[it].setsRegister(showing) || code[it].setsRegister(photo) }) return@mapNotNull null
        Triple(read, test, showing to photo)
    }
    val (read, test, registers) = sites.singleOrNull() ?: return null
    val (showing, photo) = registers
    val branch = targetOf(code, test) ?: return null
    val (same, other) = if (code[test].opcode == Opcode.IF_NE) test + 1 to branch else branch to test + 1
    val ringTaps = code.callsFrom(same).filter { it.returnType == "V" && RING_TAP_PARAMETERS.matches(it.parameterTypes.joinToString("")) }
    if (ringTaps.size != 1) return null
    val avatarTaps = code.callsFrom(other).filter { call ->
        val parameters = call.parameterTypes.map(CharSequence::toString)
        COIN_FLIP_VIEW in parameters && ringStateOf(parameters.last()) != null
    }
    val ringType = avatarTaps.singleOrNull()?.parameterTypes?.last()?.toString() ?: return null
    val state = ringStateOf(ringType) ?: return null
    // Both sides read the ring as the same field off the same register, written by neither before its
    // read nor since the hook's place, so the register holds the header there whichever way it goes.
    val ringReads = listOf(same, other).map { start ->
        (start until code.size).takeWhile { it == start || !code[it - 1].endsRun() }.firstOrNull { at ->
            code[at].opcode == Opcode.IGET_OBJECT && ((code[at] as ReferenceInstruction).reference as FieldReference).type == ringType
        } ?: return null
    }
    val ringFields = ringReads.map { ((code[it] as ReferenceInstruction).reference as FieldReference).let { f -> "${f.definingClass}->${f.name}:${f.type}" } }.toSet()
    val holders = ringReads.map { (code[it] as TwoRegisterInstruction).registerB }.toSet()
    if (ringFields.size != 1 || holders.size != 1) return null
    val holder = holders.single()
    val at = read + 2
    val sinceHook = (at..test) + (same until ringReads[0]) + (other until ringReads[1])
    if (sinceHook.any { code[it].setsRegister(holder) }) return null
    if (at in method.jumpTargets() || listOf(showing, photo, holder).any { it > 15 }) return null
    val free = try {
        method.freeLocalsAt("$RING_PATCH (a turning picture)", at, 1, except = listOf(showing, photo, holder)).single()
    } catch (crowded: PatchException) {
        patchLog.warning(crowded.message ?: "$RING_PATCH: no free register in ${method.definingClass}->${method.name}")
        return null
    }
    return CoinSideCheck(
        method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        at, test, showing, photo, side.type,
        holder, ringFields.single(), "${state.definingClass}->${state.name}:${state.type}", free,
    )
}

/** The state of a ring of type [ring]: its one instance field of an enum naming [NO_STORY_STATE], or null when it has none or several. */
private fun BytecodePatchContext.ringStateOf(ring: String): Field? =
    classDefByOrNull(ring)?.fields?.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && classDefByOrNull(field.type)?.namesNoStory() == true
    }?.singleOrNull()

/** Whether this class is an enum whose static initializer names [NO_STORY_STATE]: the ring's state. */
private fun ClassDef.namesNoStory(): Boolean =
    superclass == ENUM_CLASS && methods.any { method ->
        method.name == "<clinit>" && method.implementation?.instructions?.any {
            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == NO_STORY_STATE
        } == true
    }

/** The methods called from [start] on, up to the first return, throw or branch. */
private fun List<Instruction>.callsFrom(start: Int): List<MethodReference> {
    val calls = mutableListOf<MethodReference>()
    for (at in start until size) {
        val instruction = this[at]
        ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let { calls += it }
        if (instruction.endsRun()) break
    }
    return calls
}

private val ENDS = setOf(Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.RETURN_WIDE, Opcode.THROW)

/** Whether the code doesn't simply go on to the next instruction after this one: a branch, a return or a throw. */
private fun Instruction.endsRun(): Boolean = this is OffsetInstruction || opcode in ENDS

/** Whether this instruction writes [register], as its first register. */
private fun Instruction.setsRegister(register: Int): Boolean =
    (opcode.setsRegister() || opcode.setsWideRegister()) && (this as? OneRegisterInstruction)?.registerA?.let {
        it == register || (opcode.setsWideRegister() && it + 1 == register)
    } == true

/**
 * Where the profile header the turning picture's tap reads its ring from is built (#823, a fifth
 * time): [type]'s constructor taking [parameters], whose one return-void is at [at], with the ring
 * it stored still in [ring] there and the header in [self]. [userId] is the ring's getter of the
 * account's id. The tap keeps the header from the profile's first draw (0BCy.A01 on 460's 386614099
 * hands the coin's controller a new 0OBL only when the avatar it already drew is the one to draw),
 * so a redraw before the avatar loads leaves it reading the ring as it was before the profile loaded.
 */
internal class CoinHeaderBuild(
    val type: String,
    val parameters: List<String>,
    val at: Int,
    val ring: Int,
    val self: Int,
    val userId: String,
)

/**
 * Finds the constructor of the header the turning picture's [check] reads its ring off, or null after
 * the patch log says why, so the tap still goes through [RING_TAP_COIN_SIDE_HOOK] with the header it
 * holds: the one constructor storing the ring, where nothing writes the ring's register between that
 * store and the constructor's one return-void, its last instruction, which nothing jumps to.
 */
internal fun BytecodePatchContext.findCoinHeaderBuild(check: CoinSideCheck): CoinHeaderBuild? {
    fun skip(why: String): CoinHeaderBuild? {
        patchLog.warning("$RING_PATCH: $why. A turning picture's tap reads the profile as it first drew.")
        return null
    }
    val header = check.ring.substringBefore("->")
    val ringName = check.ring.substringAfter("->").substringBefore(":")
    val ringType = check.ring.substringAfterLast(":")
    val ringClass = classDefByOrNull(ringType) ?: return skip("this build has no $ringType")
    if (AccessFlags.INTERFACE.isSet(ringClass.accessFlags)) return skip("the header's ring $ringType is an interface")
    val getters = ringClass.methods.count {
        it.name == RING_USER_ID && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;" &&
            !AccessFlags.STATIC.isSet(it.accessFlags)
    }
    if (getters != 1) return skip("the header's ring $ringType has no $RING_USER_ID")
    val userId = "$ringType->$RING_USER_ID()Ljava/lang/String;"
    val constructors = classDefByOrNull(header)?.methods?.filter { it.name == "<init>" } ?: emptyList()
    val builds = constructors.mapNotNull { constructor ->
        val code = constructor.implementation?.instructions?.toList() ?: return@mapNotNull null
        val self = constructor.localRegisterCount()
        val store = code.indices.singleOrNull { at ->
            val field = (code[at] as? ReferenceInstruction)?.reference as? FieldReference
            code[at].opcode == Opcode.IPUT_OBJECT && (code[at] as TwoRegisterInstruction).registerB == self &&
                field?.definingClass == header && field.name == ringName && field.type == ringType
        } ?: return@mapNotNull null
        val ring = (code[store] as TwoRegisterInstruction).registerA
        val at = code.indices.singleOrNull { code[it].opcode in ENDS } ?: return@mapNotNull null
        if (code[at].opcode != Opcode.RETURN_VOID || at != code.lastIndex || at in constructor.jumpTargets()) return@mapNotNull null
        if ((store + 1 until at).any { code[it].setsRegister(ring) || code[it].setsRegister(self) } || ring > 15 || self > 15) return@mapNotNull null
        CoinHeaderBuild(header, constructor.parameterTypes.map(CharSequence::toString), at, ring, self, userId)
    }
    return builds.singleOrNull() ?: skip("${builds.size} constructors of $header store its ring the way the hook was written for, not one")
}

/**
 * Right before the header's [build] returns: the account's id, off the ring it just stored, goes to
 * [RING_TAP_COIN_BOUND_HOOK] with the header, past it when the ring is null.
 */
internal fun BytecodePatchContext.applyCoinHeaderBuild(build: CoinHeaderBuild) {
    val method = mutableClassDefBy(build.type).methods.single {
        it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == build.parameters
    }
    method.addInstructionsWithLabels(
        build.at,
        """
            if-eqz v${build.ring}, :built
            invoke-virtual { v${build.ring} }, ${build.userId}
            move-result-object v${build.ring}
            invoke-static { v${build.ring}, v${build.self} }, $RING_TAP_COIN_BOUND_HOOK
        """,
        ExternalLabel("built", method.getInstruction(build.at)),
    )
}

/**
 * Before the turning picture's [check]: with [fresh], the header the tap holds goes with its
 * account's id to [RING_TAP_COIN_HEADER_HOOK], which may answer the account's newer header, on the
 * holder's register, cast back to the header. Then the header's ring and its state go to
 * [RING_TAP_COIN_SIDE_HOOK] with the side showing and the photo's side, and its answer comes back on
 * the side's register, cast to the side's enum, for Instagram's own test.
 */
internal fun BytecodePatchContext.applyCoinSide(check: CoinSideCheck, fresh: CoinHeaderBuild? = null) {
    val method = mutableClassDefBy(check.type).methods.single {
        it.name == check.name && it.returnType == check.returnType && it.parameterTypes.map(CharSequence::toString) == check.parameters
    }
    val newer = fresh?.let {
        """
            iget-object v${check.free}, v${check.holder}, ${check.ring}
            invoke-virtual { v${check.free} }, ${it.userId}
            move-result-object v${check.free}
            invoke-static { v${check.free}, v${check.holder} }, $RING_TAP_COIN_HEADER_HOOK
            move-result-object v${check.holder}
            check-cast v${check.holder}, ${it.type}
        """
    }.orEmpty()
    method.addInstructions(
        check.at,
        newer + """
            iget-object v${check.free}, v${check.holder}, ${check.ring}
            iget-object v${check.free}, v${check.free}, ${check.state}
            invoke-static { v${check.side}, v${check.photo}, v${check.free} }, $RING_TAP_COIN_SIDE_HOOK
            move-result-object v${check.side}
            check-cast v${check.side}, ${check.sideType}
        """,
    )
}
