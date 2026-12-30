/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val CAPTION_IN_PLACE_PATCH = "Expand captions"

internal const val CAPTION_IN_PLACE_STATUS = "captionInPlace"

internal const val CAPTION_IN_PLACE = "$EXTENSION_PACKAGE/feed/CaptionInPlace;->inPlace(Ljava/lang/Object;I)Z"

/** The schema name the caption tap's method asks the post for its caption length under, which it loads itself. */
internal const val CAPTION_TAP_SCHEMA = "itas-android"

/** The caption length past which Instagram sends a caption to the comments sheet even when it says in place. */
internal const val LONGEST_IN_PLACE = 0x898

private const val SEARCH_CONTEXT = "Lcom/instagram/search/common/analytics/SearchContext;"
private const val HASH_MAP = "Ljava/util/HashMap;"

/** The caption tap's method: its class and name, the register holding its surface and the one holding its first boolean. */
internal class CaptionInPlaceSite(val type: String, val name: String, val surface: Int, val inPlace: Int)

private fun refuse(detail: String): Nothing = throw PatchException("$CAPTION_IN_PLACE_PATCH: the caption tap: $detail")

/**
 * Whether [method] of [type] has the caption tap's shape: static and void, taking the post, the
 * caption's surface, the caption's delegate and three more objects, a SearchContext, an instance of
 * its own class, the caption, a HashMap and three booleans, in that order (01hP.A0B on 386614099).
 */
internal fun isCaptionTap(type: String, method: Method): Boolean {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "V") return false
    val parameters = method.parameterTypes.map(CharSequence::toString)
    if (parameters.size != 11) return false
    return parameters.subList(0, 4).all { it.startsWith("L") } && parameters[4] == SEARCH_CONTEXT &&
        parameters[5] == type && parameters[6].startsWith("L") && parameters[7] == HASH_MAP &&
        parameters.subList(8, 11) == listOf("Z", "Z", "Z")
}

/**
 * Finds the one method both caption spans call when tapped (discussion #1168): "more" at the end of
 * a cut caption and the caption's text. It has [isCaptionTap]'s shape, loads [CAPTION_TAP_SCHEMA] and
 * [LONGEST_IN_PLACE], and its first branch tests its first boolean, which picks between the event that
 * opens the caption on the post and the comments sheet. The hook goes in front of its first instruction,
 * which nothing jumps to, so both registers must fit a plain invoke. Fails before anything changes
 * otherwise, since that's an update this patch hasn't seen.
 */
internal fun findCaptionInPlace(): CaptionInPlaceSite {
    val found = classesLoadingString(CAPTION_TAP_SCHEMA).flatMap { classDef ->
        classDef.methods.filter { method ->
            isCaptionTap(classDef.type, method) && loadsString(method, CAPTION_TAP_SCHEMA) &&
                method.implementation?.instructions?.any {
                    (it.opcode == Opcode.CONST_16 || it.opcode == Opcode.CONST) &&
                        (it as NarrowLiteralInstruction).narrowLiteral == LONGEST_IN_PLACE
                } == true
        }
    }
    val method = found.singleOrNull() ?: refuse("expected one method of its shape holding $CAPTION_TAP_SCHEMA and " +
        "${"0x%x".format(LONGEST_IN_PLACE)}, found ${found.size}")
    val where = "${method.definingClass}->${method.name}"
    val code = method.implementation!!.instructions.toList()
    // Every parameter is one register wide, so they're the method's last eleven.
    val first = method.implementation!!.registerCount - 11
    val surface = first + 1
    val inPlace = first + 8
    val branch = code.firstOrNull { it.opcode == Opcode.IF_EQZ || it.opcode == Opcode.IF_NEZ }
        ?: refuse("$where never branches on its booleans")
    if ((branch as OneRegisterInstruction).registerA != inPlace) refuse("$where's first branch doesn't test its first boolean")
    if (0 in method.jumpTargets()) refuse("something in $where jumps to its first instruction")
    if (surface > 15 || inPlace > 15) refuse("$where keeps its surface in v$surface and its first boolean in v$inPlace")
    return CaptionInPlaceSite(method.definingClass, method.name, surface, inPlace)
}

internal const val REEL_CAPTION_IN_PLACE_STATUS = "reelCaptionInPlace"

internal const val REEL_CAPTION_IN_PLACE =
    "$EXTENSION_PACKAGE/feed/CaptionInPlace;->reelDelegate(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

private const val SIGNED_IN = "Lcom/instagram/common/session/UserSession;"

/** The reel caption tap's method: its class, name and parameters, and the registers holding its surface and its delegate. */
internal class ReelCaptionTapSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val surface: Int,
    val delegate: Int,
)

/**
 * Whether [method] has the reel caption tap's shape: static and void, taking the signed-in session, the
 * post, the caption's surface, its delegate, two more objects, a SearchContext, a HashMap and three
 * booleans, in that order (0Jf2.A04 on 386614099).
 */
internal fun isReelCaptionTap(method: Method): Boolean {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "V") return false
    val parameters = method.parameterTypes.map(CharSequence::toString)
    if (parameters.size != 11) return false
    return parameters[0] == SIGNED_IN && parameters.subList(1, 6).all { it.startsWith("L") } &&
        parameters[6] == SEARCH_CONTEXT && parameters[7] == HASH_MAP && parameters.subList(8, 11) == listOf("Z", "Z", "Z")
}

private fun refuseReelTap(detail: String): Nothing = throw PatchException("$CAPTION_IN_PLACE_PATCH: the reel caption tap: $detail")

/**
 * Finds where a tap on a reel's caption or its "more" lands (discussion #1168): the one method of
 * [isReelCaptionTap]'s shape that makes the event the feed's caption tap ([feed]) posts to open a caption
 * on the post, and takes the delegate the feed's tap takes. The events are the classes the feed's tap makes
 * that the app defines, which leaves out the framework types it makes. Its first boolean is whether the caption is
 * open already, and picks that event, which opens it, or its sibling, which closes it. Either event takes
 * the delegate, which Instagram's caption controller asks to open the caption, and a reel's delegate opens
 * the caption and comments sheet instead. With no delegate the controller opens and closes the caption in
 * place with its own, as it does on the feeds. The hook goes in front of the first instruction, which
 * nothing jumps to, so both registers must fit a plain invoke. Fails before anything changes otherwise.
 */
internal fun findReelCaptionTap(feed: CaptionInPlaceSite): ReelCaptionTapSite {
    val tap = classDefBy(feed.type).methods.single { it.name == feed.name && isCaptionTap(feed.type, it) }
    val delegateType = tap.parameterTypes[2].toString()
    val events = tap.implementation!!.instructions.filter { it.opcode == Opcode.NEW_INSTANCE }
        .map { ((it as ReferenceInstruction).reference as TypeReference).type }
        .filter { classDefByOrNull(it) != null }.distinct()
    val found = events.flatMap { event ->
        classesCreating(event).flatMap { classDef ->
            classDef.methods.filter { method ->
                isReelCaptionTap(method) && method.parameterTypes[3].toString() == delegateType &&
                    method.implementation?.instructions?.any {
                        it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == event
                    } == true
            }
        }
    }.distinctBy { "${it.definingClass}->${it.name}" }
    val method = found.singleOrNull() ?: refuseReelTap("expected one method of its shape making the feed tap's event, found ${found.size}")
    val where = "${method.definingClass}->${method.name}"
    // Every parameter is one register wide, so they're the method's last eleven.
    val first = method.implementation!!.registerCount - 11
    val surface = first + 2
    val delegate = first + 3
    if (0 in method.jumpTargets()) refuseReelTap("something in $where jumps to its first instruction")
    if (surface > 15 || delegate > 15) refuseReelTap("$where keeps its surface in v$surface and its delegate in v$delegate")
    return ReelCaptionTapSite(method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString), surface, delegate)
}

/** [findReelCaptionTap], or null with a note, so the feed's half still goes in. */
internal fun findReelCaptionTapOrWarn(feed: CaptionInPlaceSite): ReelCaptionTapSite? = try {
    findReelCaptionTap(feed)
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $CAPTION_IN_PLACE_PATCH goes in without opening captions on the reel.")
    null
}

/**
 * First thing in the reel caption tap, hands its surface and its delegate to [REEL_CAPTION_IN_PLACE] and
 * puts the answer back as the delegate: Instagram's own, or none for a reel's caption with Open captions on
 * the reel on, which leaves the caption controller to open or close it in place.
 */
internal fun writeReelCaptionTap(site: ReelCaptionTapSite) {
    val method = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    method.addInstructions(
        0,
        """
            invoke-static { v${site.surface}, v${site.delegate} }, $REEL_CAPTION_IN_PLACE
            move-result-object v${site.delegate}
            check-cast v${site.delegate}, ${site.parameters[3]}
        """,
    )
}

internal const val REEL_CAPTION_EVENT =
    "$EXTENSION_PACKAGE/feed/CaptionInPlace;->reelEventDelegate(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

/** The tap area the caption's screen logs when it opens a reel's caption in place, which it loads itself. */
internal const val CAPTION_SEE_MORE = "see_more"

private const val INTEGER = "Ljava/lang/Integer;"

/**
 * The method the caption's screen hears both caption events in: its class and name, the registers holding
 * its surface, its delegate and its own instance, and the field holding the screen's own delegate.
 */
internal class ReelCaptionEventSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val surface: Int,
    val delegate: Int,
    val owner: Int,
    val own: String,
    val ownType: String,
)

/**
 * Whether [method] of [type] has the caption events' shape: static and void, taking the feed tap's first four
 * ([shared]: the post, the surface, the delegate and the fourth object), one more object, a SearchContext, an
 * instance of its own class, an Integer, a HashMap and two booleans, in that order (04gB.A00 on 386614099).
 */
internal fun isCaptionEvents(type: String, method: Method, shared: List<String>): Boolean {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "V") return false
    val parameters = method.parameterTypes.map(CharSequence::toString)
    if (parameters.size != 11) return false
    return parameters.subList(0, 4) == shared && parameters[4].startsWith("L") && parameters[5] == SEARCH_CONTEXT &&
        parameters[6] == type && parameters[7] == INTEGER && parameters[8] == HASH_MAP && parameters.subList(9, 11) == listOf("Z", "Z")
}

private fun refuseEvents(detail: String): Nothing = throw PatchException("$CAPTION_IN_PLACE_PATCH: the caption events: $detail")

/**
 * Finds where the caption's screen hears the events both caption taps post (discussion #1168): the one method
 * of [isCaptionEvents]'s shape holding [CAPTION_TAP_SCHEMA] and [CAPTION_SEE_MORE]. It asks the event's delegate, or
 * the screen's own when the event has none, to open or close the caption, once. A reel's delegate opens the
 * caption sheet, and the screen's own opens and closes the caption in place. Every caption piece on a reel
 * posts these events, the feed's caption spans the Reels viewer draws too, which never reach the reel caption
 * tap ([findReelCaptionTap]), so the delegate is swapped here as well. The hook goes in front of the first
 * instruction, which nothing jumps to, using the three registers below the parameters. Fails before anything
 * changes otherwise.
 */
internal fun findReelCaptionEvents(feed: CaptionInPlaceSite): ReelCaptionEventSite {
    val tap = classDefBy(feed.type).methods.single { it.name == feed.name && isCaptionTap(feed.type, it) }
    val shared = tap.parameterTypes.take(4).map(CharSequence::toString)
    val delegateType = shared[2]
    val found = classesLoadingString(CAPTION_TAP_SCHEMA).flatMap { classDef ->
        classDef.methods.filter { isCaptionEvents(classDef.type, it, shared) && loadsString(it, CAPTION_SEE_MORE) }
    }
    val method = found.singleOrNull() ?: refuseEvents("expected one method of its shape holding $CAPTION_TAP_SCHEMA and $CAPTION_SEE_MORE, found ${found.size}")
    val where = "${method.definingClass}->${method.name}"
    val asks = method.implementation!!.instructions.count {
        (it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
            ((it as ReferenceInstruction).reference as MethodReference).definingClass == delegateType
    }
    if (asks != 1) refuseEvents("$where asks the delegate $asks times")
    val own = classDefBy(method.definingClass).fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && classDefByOrNull(field.type)?.interfaces?.contains(delegateType) == true
    }
    val field = own.singleOrNull() ?: refuseEvents("${method.definingClass} keeps ${own.size} delegates of its own")
    // Every parameter is one register wide, so they're the method's last eleven.
    val first = method.implementation!!.registerCount - 11
    if (first < 3) refuseEvents("$where has only $first registers below its parameters")
    if (0 in method.jumpTargets()) refuseEvents("something in $where jumps to its first instruction")
    return ReelCaptionEventSite(
        method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString),
        surface = first + 1, delegate = first + 2, owner = first + 6,
        own = "${field.definingClass}->${field.name}:${field.type}", ownType = delegateType,
    )
}

/** [findReelCaptionEvents], or null with a note, so the rest still goes in. */
internal fun findReelCaptionEventsOrWarn(feed: CaptionInPlaceSite): ReelCaptionEventSite? = try {
    findReelCaptionEvents(feed)
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $CAPTION_IN_PLACE_PATCH goes in without keeping the feed's caption spans on a reel.")
    null
}

/**
 * First thing where the caption's screen hears a caption event, hands the event's surface, its delegate and
 * the screen's own delegate to [REEL_CAPTION_EVENT] and puts the answer back as the delegate: the event's, or
 * the screen's own for a reel's caption with Open captions on the reel on, which opens or closes it in place.
 * Its parameters sit above v15, so they're copied down into v0 to v2 first, which the method sets before
 * reading.
 */
internal fun writeReelCaptionEvents(site: ReelCaptionEventSite) {
    val method = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    method.addInstructions(
        0,
        """
            move-object/from16 v0, v${site.surface}
            move-object/from16 v1, v${site.delegate}
            move-object/from16 v2, v${site.owner}
            iget-object v2, v2, ${site.own}
            invoke-static { v0, v1, v2 }, $REEL_CAPTION_EVENT
            move-result-object v1
            check-cast v1, ${site.ownType}
            move-object/from16 v${site.delegate}, v1
        """,
    )
}

/** [findCaptionInPlace], or null with a note, so the rest of Expand captions still goes in. */
internal fun findCaptionInPlaceOrWarn(): CaptionInPlaceSite? = try {
    findCaptionInPlace()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $CAPTION_IN_PLACE_PATCH goes in without opening captions on the post.")
    null
}

/**
 * First thing in the caption tap, hands its surface and its first boolean to [CAPTION_IN_PLACE] and
 * puts the answer back in the boolean: Instagram's own, or true for a feed's caption with Open
 * captions on the post on, which takes the branch that opens the caption on the post.
 */
internal fun writeCaptionInPlace(site: CaptionInPlaceSite) {
    val method = mutableClassDefBy(site.type).methods.single { it.name == site.name && isCaptionTap(site.type, it) }
    method.addInstructions(
        0,
        """
            invoke-static { v${site.surface}, v${site.inPlace} }, $CAPTION_IN_PLACE
            move-result v${site.inPlace}
        """,
    )
}
