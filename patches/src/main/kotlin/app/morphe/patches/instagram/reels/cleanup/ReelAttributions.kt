/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val HIDE_ATTRIBUTION = "$DECLUTTER->hideAttribution(Ljava/lang/Object;)Z"

/** What the render of the row of attributions under a reel's caption names itself with, on 460. */
internal const val ORGANIC_ATTRIBUTION = "OrganicAttributionComponent"

/** Types the attributions' enum has to name, so the row is known to be handed them. */
internal val ATTRIBUTION_TYPES = listOf("RAY_BAN_STORIES", "STICKER_ANYTHING")

private const val ATTRIBUTIONS_PART = "Clean up Reels, the labels under a reel's caption"
private const val ITERATOR_HAS_NEXT = "Ljava/util/Iterator;->hasNext()Z"
private const val ITERATOR_NEXT = "Ljava/util/Iterator;->next()Ljava/lang/Object;"

/**
 * Where the row's render goes over its attributions, in [method]: at instruction [at], right after it
 * casts the one in v[entry] to its attribution class, whose field [type] holds the attribution's enum.
 * The hook reads that into v[free], asks [HIDE_ATTRIBUTION], and on a yes goes back to the loop's
 * hasNext at instruction [next], so the attribution is never added.
 */
internal class AttributionSkip(val method: Method, val at: Int, val entry: Int, val type: String, val free: Int, val next: Int)

/**
 * Finds where the row of attributions under a reel's caption picks up each attribution, or null after
 * the patch log says why, so the patch goes in without it (#1046).
 *
 * Instagram 459 moved the Ray-Ban Meta glasses label from the pills above the author into this row,
 * which also holds a reel's music, location and effect. The render naming itself [ORGANIC_ATTRIBUTION]
 * (`LX/0Ywi;->A0p` on 386614099) walks a list with an iterator, and for each entry tests it against
 * the attribution class, casts it, and builds the attribution's component from it. That class keeps
 * the attribution's type in one field, an enum naming [ATTRIBUTION_TYPES] (`LX/0iba;->A09:LX/0B9M;`).
 */
internal fun BytecodePatchContext.findAttributionSkipWhereItFits(): AttributionSkip? {
    fun skip(why: String): AttributionSkip? {
        patchLog.warning("$ATTRIBUTIONS_PART: $why. Hide promotion buttons on reels goes in without the glasses and Cutouts labels.")
        return null
    }
    val renders = classesLoadingString(ORGANIC_ATTRIBUTION).flatMap { owner ->
        owner.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && loadsString(it, ORGANIC_ATTRIBUTION) }
    }
    val sites = try {
        renders.flatMap { attributionSkips(it) }
    } catch (failure: PatchException) {
        return skip(failure.message ?: "the row's loop doesn't fit")
    }
    return sites.singleOrNull()
        ?: skip("expected one loop over attributions typed by an enum naming $ATTRIBUTION_TYPES in a method loading \"$ORGANIC_ATTRIBUTION\", found ${sites.size}")
}

/** Each place in [method] that tests, casts and then reads an attribution whose class keeps the enum. */
private fun BytecodePatchContext.attributionSkips(method: Method): List<AttributionSkip> {
    val code = method.implementation!!.instructions.toList()
    val what = "$ATTRIBUTIONS_PART: ${method.definingClass}->${method.name}"
    return (0 until code.size - 2).mapNotNull { test ->
        if (code[test].opcode != Opcode.INSTANCE_OF) return@mapNotNull null
        val tested = code[test] as TwoRegisterInstruction
        val attribution = ((code[test] as ReferenceInstruction).reference as TypeReference).type
        val branch = code[test + 1]
        val cast = code[test + 2]
        if (branch.opcode != Opcode.IF_EQZ || (branch as OneRegisterInstruction).registerA != tested.registerA) return@mapNotNull null
        if (cast.opcode != Opcode.CHECK_CAST || (cast as OneRegisterInstruction).registerA != tested.registerB) return@mapNotNull null
        if (((cast as ReferenceInstruction).reference as TypeReference).type != attribution) return@mapNotNull null
        val type = typeField(attribution) ?: return@mapNotNull null
        val entry = tested.registerB
        // The entry comes off an iterator's next, whose hasNext the loop goes back to.
        val taken = (test - 1 downTo 0).firstOrNull { code[it].calls(ITERATOR_NEXT) }
            ?: throw PatchException("$what tests an attribution it took off no iterator")
        if (code.getOrNull(taken + 1)?.let { it.opcode == Opcode.MOVE_RESULT_OBJECT && (it as OneRegisterInstruction).registerA == entry } != true) {
            throw PatchException("$what doesn't keep the iterator's next in v$entry")
        }
        val iterator = code[taken].firstRegister()
        val next = (taken - 1 downTo 0).firstOrNull { code[it].calls(ITERATOR_HAS_NEXT) && code[it].firstRegister() == iterator }
            ?: throw PatchException("$what asks its iterator's next without its hasNext")
        val jumps = method.jumpTargets()
        if (next !in jumps) throw PatchException("$what doesn't come back to its iterator's hasNext at instruction $next")
        val at = test + 3
        if (at in jumps) throw PatchException("$what jumps to just after it casts the attribution, so the hook would be skipped")
        val free = method.freeLocalsAt(what, at, 1, targets = listOf(next)).single()
        AttributionSkip(method, at, entry, type, free, next)
    }
}

/** The one instance field of [attribution] holding an enum that names [ATTRIBUTION_TYPES], or null. */
private fun BytecodePatchContext.typeField(attribution: String): String? {
    val fields = classDefByOrNull(attribution)?.fields?.toList().orEmpty()
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && namesAttributionTypes(it.type) }
    return fields.singleOrNull()?.let { "$attribution->${it.name}:${it.type}" }
}

private fun BytecodePatchContext.namesAttributionTypes(type: String): Boolean {
    val enum = classDefByOrNull(type) ?: return false
    if (enum.superclass != "Ljava/lang/Enum;") return false
    val named = enum.methods.filter { it.name == "<clinit>" }.flatMap { initializer ->
        initializer.implementation?.instructions?.toList().orEmpty().mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
    }.toSet()
    return ATTRIBUTION_TYPES.all { it in named }
}

private fun Instruction.calls(method: String): Boolean =
    (opcode == Opcode.INVOKE_INTERFACE || opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
        ((this as ReferenceInstruction).reference as MethodReference).toString() == method

private fun Instruction.firstRegister(): Int = when (this) {
    is RegisterRangeInstruction -> startRegister
    is FiveRegisterInstruction -> registerC
    else -> -1
}

/**
 * Only called with what [findAttributionSkipWhereItFits] found: right after the render casts an
 * attribution, it hands the attribution's type to [HIDE_ATTRIBUTION] and skips to the next one on a
 * yes. The type comes off the attribution the render has just cast, so the hook adds no failure of
 * its own.
 */
internal fun BytecodePatchContext.skipPromotedAttributions(site: AttributionSkip) {
    val found = site.method
    val method = mutableClassDefBy(found.definingClass).methods.single {
        it.name == found.name && it.returnType == found.returnType &&
            it.parameterTypes.map(CharSequence::toString) == found.parameterTypes.map(CharSequence::toString)
    }
    if (method.getInstruction(site.at - 1).opcode != Opcode.CHECK_CAST || !method.getInstruction(site.next).calls(ITERATOR_HAS_NEXT)) {
        throw PatchException("$ATTRIBUTIONS_PART: ${found.definingClass}->${found.name} changed after its loop was found")
    }
    method.addInstructionsWithLabels(
        site.at,
        """
            move-object/from16 v${site.free}, v${site.entry}
            iget-object v${site.free}, v${site.free}, ${site.type}
            invoke-static/range { v${site.free} .. v${site.free} }, $HIDE_ATTRIBUTION
            move-result v${site.free}
            if-nez v${site.free}, :next
        """,
        ExternalLabel("next", method.getInstruction(site.next)),
    )
}
