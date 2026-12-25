/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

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
internal fun BytecodePatchContext.findCaptionInPlace(): CaptionInPlaceSite {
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

/** [findCaptionInPlace], or null with a warning, so the rest of Expand captions still goes in. */
internal fun BytecodePatchContext.findCaptionInPlaceOrWarn(): CaptionInPlaceSite? = try {
    findCaptionInPlace()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $CAPTION_IN_PLACE_PATCH goes in without opening captions on the post.")
    null
}

/**
 * First thing in the caption tap, hands its surface and its first boolean to [CAPTION_IN_PLACE] and
 * puts the answer back in the boolean: Instagram's own, or true for a feed's caption with Open
 * captions on the post on, which takes the branch that opens the caption on the post.
 */
internal fun BytecodePatchContext.writeCaptionInPlace(site: CaptionInPlaceSite) {
    val method = mutableClassDefBy(site.type).methods.single { it.name == site.name && isCaptionTap(site.type, it) }
    method.addInstructions(
        0,
        """
            invoke-static { v${site.surface}, v${site.inPlace} }, $CAPTION_IN_PLACE
            move-result v${site.inPlace}
        """,
    )
}
