/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.heldField
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.namedRegisters
import app.morphe.util.reachingWrites
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import app.morphe.patches.instagram.misc.extension.modelMediaHelpers
import app.morphe.patches.instagram.misc.extension.modelUser

internal const val FEED_OPENING = "$REEL_ORIGIN->openingFromFeed(Ljava/lang/Object;)V"

/** What a feed post's header tap names the profile it opens, the entry point Instagram logs. */
internal const val FEED_HEADER = "media_username"

/** The key a post's author has in the server's tree. */
private const val AUTHOR_KEY = "user"
internal val BytecodePatchContext.POST_AUTHOR: String get() = modelUser
internal val BytecodePatchContext.AUTHOR_LOOKUPS: String get() = modelMediaHelpers

/** A header tap's read of its post's media: the method, the read's index, and the register it reads into. */
internal class FeedHeaderTap(val type: String, val name: String, val parameters: List<String>, val read: Int, val register: Int)

private fun refuseTap(why: String): Nothing = throw PatchException("$REEL_ORIGIN_PATCH: $why")

/**
 * Every feed post's header tap (#795): the methods loading [FEED_HEADER] that read a post's Media out
 * of the tap's event and hand it to MediaExtKt's look-up of the post's author, or read the author
 * off it themselves ([headerReads]). 456.1 has two (0BSh, 0H6x) and 457 has two (05YX, 09Jh), whose
 * event no longer carries the post's User. 460 has two (08fW, 08rF), with the look-up written in.
 * A merged tap building its media from a tree instead (456.1's 0BRD.A08, 457's 08Zy.A0O) isn't one.
 * Each reads it once, and nothing jumps to just past the read, where the hook goes. The extension
 * has openingFromFeed.
 */
internal fun BytecodePatchContext.findFeedHeaderTaps(): List<FeedHeaderTap> {
    val methods = classesLoadingString(FEED_HEADER).flatMap { it.methods }.filter { loadsString(it, FEED_HEADER) }
    val taps = methods.mapNotNull { method ->
        val code = method.implementation?.instructions?.toList() ?: return@mapNotNull null
        val reads = headerReads(code)
        if (reads.isEmpty()) return@mapNotNull null
        val where = "${method.definingClass}->${method.name}"
        val (read, register) = reads.singleOrNull() ?: refuseTap("$where reads a post's media for its header ${reads.size} times, not once")
        if (read + 1 !in code.indices) refuseTap("$where ends on its read of the post's media")
        if (read + 1 in method.jumpTargets()) refuseTap("something in $where jumps to just past its read of the post's media")
        FeedHeaderTap(method.definingClass, method.name, method.parameterTypes.map(Any::toString), read, register)
    }
    if (taps.isEmpty()) refuseTap("no method loading $FEED_HEADER reads a post's $MEDIA it looks its $POST_AUTHOR up by")
    requireFeedOpening()
    return taps
}

/** The extension's openingFromFeed, which every feed hook calls. */
private fun BytecodePatchContext.requireFeedOpening() {
    classDefByOrNull(REEL_ORIGIN)?.methods?.singleOrNull {
        it.name == "openingFromFeed" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuseTap("extension has no public static openingFromFeed(Ljava/lang/Object;)V")
}

/** [findFeedHeaderTaps], or none after the patch log says why: the patch still goes in for reels opened from Reels. */
internal fun BytecodePatchContext.findFeedHeaderTapsOrWarn(): List<FeedHeaderTap> = try {
    findFeedHeaderTaps()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in for reels opened from Reels alone.")
    emptyList()
}

/**
 * Hands the post's media to the extension right after the tap reads it. The call reads only the
 * register the read just wrote and returns nothing, so nothing of Instagram's changes. The read is
 * found again on the method being written, where another patch may have put code in front of it.
 */
internal fun BytecodePatchContext.hookFeedHeaderTap(tap: FeedHeaderTap) {
    val method = mutableClassDefBy(tap.type).methods.single {
        it.name == tap.name && it.parameterTypes.map(Any::toString) == tap.parameters
    }
    val code = method.implementation?.instructions?.toList() ?: refuseTap("${tap.type}->${tap.name} has no body")
    val (read, register) = headerReads(code).singleOrNull()
        ?: refuseTap("${tap.type}->${tap.name} no longer reads the post's media once")
    if (read + 1 in method.jumpTargets()) refuseTap("something in ${tap.type}->${tap.name} jumps to just past its read of the post's media")
    method.addInstructions(read + 1, "invoke-static/range { v$register .. v$register }, $FEED_OPENING")
}

/**
 * The label Instagram's systrace gives the feed header's profile open. A tap on a post's name or
 * picture that opens the author's profile goes through the methods carrying it (00QE.A06 and its
 * static twin 00QE.A04 on 456, each taking the post's Media; 06cR.A07 and 06cR.A01 on 459, taking
 * none).
 */
internal const val FEED_PROFILE_OPEN = "DefaultMediaHeaderViewBinderDelegateImpl.gotoUserProfile"

/**
 * A feed header's profile open: where the hook goes and the register holding the post's media there.
 * With [before] null the hook goes first in the labelled method [type]->[name], and [media] is its
 * Media parameter's `p` number. Otherwise it goes right before the [nth] call of [before], a labelled
 * method taking no Media, in its caller [type]->[name], and [media] is the `v` register holding the
 * post's media there. With [atRead] the caller has something else in that register by the call, so the
 * hook goes right after its read of the media instead ([mediaReadBefore]).
 */
internal class FeedProfileOpen(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val media: Int,
    val before: String? = null,
    val nth: Int = 0,
    val atRead: Boolean = false,
)

/**
 * Every method labelled [FEED_PROFILE_OPEN], each with the one Media parameter it hands on (#795).
 * The name tap on a feed post reaches them, not the header events [findFeedHeaderTaps] reads, on
 * the main feed of 456 at least. A labelled method taking no Media, as both are on 459, is hooked
 * where it's called instead ([mediaHandedTo]). The extension has openingFromFeed.
 */
internal fun BytecodePatchContext.findFeedProfileOpens(): List<FeedProfileOpen> {
    val methods = classesLoadingString(FEED_PROFILE_OPEN).flatMap { it.methods }.filter { loadsString(it, FEED_PROFILE_OPEN) }
    if (methods.isEmpty()) refuseTap("no method loads $FEED_PROFILE_OPEN")
    val opens = methods.flatMap { method ->
        val where = "${method.definingClass}->${method.name}"
        val types = method.parameterTypes.map(Any::toString)
        val media = types.withIndex().filter { it.value == MEDIA }
        if (media.isEmpty()) return@flatMap mediaHandedTo(method)
        val at = media.singleOrNull()?.index ?: refuseTap("$where takes ${media.size} of $MEDIA, not one")
        val first = if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
        val register = first + types.take(at).sumOf { if (it == "J" || it == "D") 2 else 1 }
        listOf(FeedProfileOpen(method.definingClass, method.name, types, register))
    }
    requireFeedOpening()
    return opens
}

/**
 * The places right before each call of [open], a labelled profile open taking no Media, with the
 * register its caller holds the post's media in there ([heldMedia]). On 459 (386513489) 06cR.A07
 * takes a tree model each of its four callers (06cR.F9f, FAF, FAU and FAb, the header's taps) makes
 * from its Media parameter, and 06cR.A01 a part of the post's tree, handed it by 06cR.FAJ from its
 * Media parameter and by 0Cdl.A0E, which keeps the post's Media in a field. 460's 0ZDT.A0J, the same
 * caller, puts a key in the media's register before the call, so it hands the media over as it reads
 * it. A caller with no Media at all is passed over: 460's 06bR.FHj, the tap on a paid partnership's
 * sponsor, gets a part of the post's tree, and it opens the sponsor's profile, not the author's.
 * Fails when nothing calls [open], or no caller has a Media, or one holds no one Media where it calls it.
 */
private fun BytecodePatchContext.mediaHandedTo(open: Method): List<FeedProfileOpen> {
    val where = "${open.definingClass}->${open.name}"
    val target = open.descriptor()
    val callers = classesCalling(open.definingClass, open.name, open.parameterTypes.map(Any::toString), open.returnType)
        .flatMap { it.methods }.filter { method -> method.originCode().any { it.calledDescriptor() == target } }
    if (callers.isEmpty()) refuseTap("$where takes no $MEDIA, and nothing calls it")
    val media = MEDIA
    val holding = callers.filter { caller -> caller.parameterTypes.any { it.toString() == media } || caller.originCode().any { it.readsField(media) } }
    if (holding.isEmpty()) refuseTap("no caller of $where has a $media")
    return holding.flatMap { caller ->
        val code = caller.originCode()
        code.indices.filter { code[it].calledDescriptor() == target }.mapIndexed { nth, at ->
            val held = heldMedia(caller, code, at)
            val register = held ?: mediaReadBefore(caller, code, at)?.let { (code[it] as TwoRegisterInstruction).registerA }
                ?: refuseTap("${caller.definingClass}->${caller.name} calls $where holding no one $media")
            FeedProfileOpen(caller.definingClass, caller.name, caller.parameterTypes.map(Any::toString), register, target, nth, atRead = held == null)
        }
    }
}

/** Whether this reads an object field of the class [type]. */
private fun Instruction.readsField(type: String): Boolean =
    opcode == Opcode.IGET_OBJECT && ((this as ReferenceInstruction).reference as FieldReference).type == type

/**
 * [caller]'s one read of a [MEDIA] field, when every way to the call at [at] goes through it and
 * nothing jumps to just past it, where the hook goes. Null when there are several, or a way around it.
 */
private fun BytecodePatchContext.mediaReadBefore(caller: Method, code: List<Instruction>, at: Int): Int? {
    val media = MEDIA
    val read = code.indices.filter { code[it].readsField(media) }.singleOrNull() ?: return null
    if (read + 1 !in code.indices || read + 1 in caller.jumpTargets()) return null
    val flow = ControlFlow.of(caller)
    val seen = mutableSetOf(0)
    val pending = ArrayDeque(listOf(0))
    while (pending.isNotEmpty()) {
        val index = pending.removeFirst()
        if (index == at) return null
        val next = if (index == read) flow.exceptional[index] else flow.normal[index] + flow.exceptional[index]
        next.filter(seen::add).forEach(pending::addLast)
    }
    return read
}

/**
 * The register holding the post's media where [caller] makes the call at [at]: its one [MEDIA]
 * parameter when nothing writes over it before there, else the one register that every write
 * reaching there fills from a [MEDIA] field. Null when it holds neither, or several.
 */
private fun BytecodePatchContext.heldMedia(caller: Method, code: List<Instruction>, at: Int): Int? {
    val media = MEDIA
    val parameters = caller.parameterTypes.map(Any::toString).withIndex().filter { it.value == media }.map { it.index }
    if (parameters.size == 1) {
        val intact = try {
            caller.requireParameterIntact(REEL_ORIGIN_PATCH, parameters.single(), listOf(at))
            true
        } catch (_: PatchException) {
            false
        }
        if (intact) return caller.parameterRegisterNumber(parameters.single())
    }
    fun readsMedia(index: Int) = code[index].readsField(media)
    val read = code.indices.filter(::readsMedia).map { (code[it] as TwoRegisterInstruction).registerA }.distinct()
    return read.filter { register -> reachingWrites(caller, code, register, at).let { it.isNotEmpty() && it.all(::readsMedia) } }.singleOrNull()
}

/** [findFeedProfileOpens], or none after the patch log says why: the header taps and Reels still get theirs. */
internal fun BytecodePatchContext.findFeedProfileOpensOrWarn(): List<FeedProfileOpen> = try {
    findFeedProfileOpens()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in without the feed's name taps.")
    emptyList()
}

/**
 * Hands the post's media to the extension as the profile open starts: first in the labelled method,
 * reading the parameter nothing has written yet, or right before its caller's call of it, taking
 * the call's label so a jump onto the call goes through the hook too, or right after the caller's
 * read of the media. The call reads only that register and returns nothing, so nothing of
 * Instagram's changes.
 */
internal fun BytecodePatchContext.hookFeedProfileOpen(open: FeedProfileOpen) {
    val method = mutableClassDefBy(open.type).methods.single {
        it.name == open.name && it.parameterTypes.map(Any::toString) == open.parameters
    }
    val before = open.before
    if (before == null) {
        method.addInstructions(0, "invoke-static/range { p${open.media} .. p${open.media} }, $FEED_OPENING")
        return
    }
    val code = method.originCode()
    val at = code.indices.filter { code[it].calledDescriptor() == before }.getOrNull(open.nth)
        ?: refuseTap("${open.type}->${open.name} no longer calls $before ${open.nth + 1} time(s)")
    if (open.atRead) {
        val read = mediaReadBefore(method, code, at) ?: refuseTap("${open.type}->${open.name} no longer reads the post's media before its call")
        method.addInstructions(read + 1, "invoke-static/range { v${open.media} .. v${open.media} }, $FEED_OPENING")
        return
    }
    method.addInstructionsAtControlFlowLabel(at, "invoke-static/range { v${open.media} .. v${open.media} }, $FEED_OPENING")
}

private fun Method.originCode(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

private fun MethodReference.descriptor(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.calledDescriptor(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.descriptor()

/**
 * Where a header tap reads the post's Media it looks the author up by, as the read's index and its
 * register: each MediaExtKt look-up answering a [POST_AUTHOR] from a [MEDIA] hands on a Media
 * register, which is traced back through MediaExtKt's own Media to Media steps to an iget-object of a
 * Media field. A Media some other call answers isn't a header read. The code is read in order, which
 * these straight runs of Instagram's are.
 *
 * 460 writes that look-up into its callers: the tap reads the Media's holder, then the holder's field
 * for the server's `user` ([heldField]), so a read of that field is traced back the same way.
 */
private fun BytecodePatchContext.headerReads(code: List<Instruction>): List<Pair<Int, Int>> {
    val author by lazy { heldField(MEDIA, AUTHOR_KEY) }
    return code.indices.mapNotNull { at ->
        val call = code[at].lookup(AUTHOR_LOOKUPS)?.takeIf { it.returnType == POST_AUTHOR }
        if (call != null) return@mapNotNull mediaArgument(code[at], call)?.let { mediaSource(code, at, it) }
        if (!code[at].readsField(POST_AUTHOR)) return@mapNotNull null
        val held = author ?: return@mapNotNull null
        if ((code[at] as ReferenceInstruction).reference != held.value) return@mapNotNull null
        val holder = (code[at] as TwoRegisterInstruction).registerB
        val read = writerBefore(code, at, holder)?.takeIf { code[it].opcode == Opcode.IGET_OBJECT && (code[it] as ReferenceInstruction).reference == held.holder }
            ?: return@mapNotNull null
        mediaSource(code, read, (code[read] as TwoRegisterInstruction).registerB)
    }.distinct()
}

/** The nearest instruction before [at] writing [register], or null. */
private fun writerBefore(code: List<Instruction>, at: Int, register: Int): Int? =
    (at - 1 downTo 0).firstOrNull { code[it].opcode.setsRegister() && code[it].namedRegisters().firstOrNull() == register }

/** Where the Media in [register], handed on at [at], comes from, as [headerReads] traces it, or null. */
private tailrec fun BytecodePatchContext.mediaSource(code: List<Instruction>, at: Int, register: Int): Pair<Int, Int>? {
    val writer = writerBefore(code, at, register) ?: return null
    val written = code[writer]
    if (written.opcode == Opcode.IGET_OBJECT) {
        return if (((written as ReferenceInstruction).reference as FieldReference).type == MEDIA) writer to register else null
    }
    if (written.opcode != Opcode.MOVE_RESULT_OBJECT || writer == 0) return null
    val step = code[writer - 1].lookup(AUTHOR_LOOKUPS)?.takeIf { it.returnType == MEDIA } ?: return null
    val handed = mediaArgument(code[writer - 1], step) ?: return null
    return mediaSource(code, writer - 1, handed)
}

/** A static call to one of MediaExtKt's look-ups, or null. */
private fun Instruction.lookup(helpers: String): MethodReference? {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return null
    return ((this as ReferenceInstruction).reference as? MethodReference)?.takeIf { it.definingClass == helpers }
}

/** The register [call] hands its one [MEDIA] in, or null when it takes none or several. */
private fun BytecodePatchContext.mediaArgument(instruction: Instruction, call: MethodReference): Int? {
    val types = call.parameterTypes.map(Any::toString)
    val at = types.indexOf(MEDIA).takeIf { it >= 0 && types.lastIndexOf(MEDIA) == it } ?: return null
    return instruction.namedRegisters().getOrNull(types.take(at).sumOf { if (it == "J" || it == "D") 2 else 1 })
}
