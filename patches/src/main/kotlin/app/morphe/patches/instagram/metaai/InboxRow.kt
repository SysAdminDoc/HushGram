/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.metaai

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.util.isConditionalBranchInstruction
import app.morphe.util.reachingWrites
import app.morphe.util.readOnly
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
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val INBOX_ROW = "$EXTENSION_PACKAGE/metaai/MetaAi;->inboxRow(Ljava/lang/Object;)Ljava/lang/Object;"

/**
 * The trace name the Hatch row's renderer loads (`LX/0VtE;->A00` on 386214574). Instagram 456 dropped
 * the Compose source markers the renderer and its item callback held (HatchInboxRow.kt:48 and
 * HatchInboxRowItem.kt:12); the name stays, in the renderer alone.
 */
internal const val INBOX_ROW_NAME = "HatchInboxRow"
internal const val INBOX_SECTION_MARKER = "No section generator found for section type "

internal class InboxRowSite(val type: String, val name: String, val parameters: List<String>, val returnType: String,
                            val read: Int, val register: Int, val model: String)

/**
 * The renderer loading [INBOX_ROW_NAME] names the Hatch model without naming a renamed class, and
 * every method calling it casts its row argument to that model. Its section builder reads that model
 * into a local, checks null, and drops an ineligible model through the same null path. Later, a
 * second null branch skips only the sorted Hatch insertion. 456 moved that read out of the static
 * builder holding [INBOX_SECTION_MARKER] into the threads section's own row builder, which keeps the
 * model in a field (see [memberInboxRead]); 459's 32-bit builds inline that row builder back into the
 * static one (see [inlinedMemberInboxRead]). Discover and validate all of this before changing any
 * method, registration or model state.
 */
internal fun BytecodePatchContext.findOptionalInboxRow(): InboxRowSite {
    val renderers = classesLoadingString(INBOX_ROW_NAME).sortedBy { it.type }.flatMap { it.methods }.filter { method ->
        val parameters = method.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && parameters.size == 6 &&
            parameters.take(4).all { it.startsWith("L") } && parameters.takeLast(2) == listOf("I", "I") &&
            loadsString(method, INBOX_ROW_NAME)
    }
    val renderer = renderers.singleOrNull() ?: refuseInbox("${renderers.size} Hatch row renderers, not one")
    val model = renderer.parameterTypes[3].toString()
    // 456 calls the renderer from two item lambdas (17yw and 0Z7v on 386214574), the second moving
    // the cast row into the argument's register; each has to hand it the model.
    val callers = classesCalling(renderer.definingClass, renderer.name).sortedBy { it.type }.flatMap { it.methods }.filter { method ->
        method.rowCode().any { it.rowMethod()?.toString() == renderer.toString() }
    }
    val callbacks = callers.filter { method ->
        val code = method.rowCode()
        code.filter { it.rowMethod()?.toString() == renderer.toString() }.all { call ->
            call.rowArguments().getOrNull(3)?.let { code.castsToModel(it, model) } == true
        }
    }
    if (callers.isEmpty() || callbacks.size != callers.size) {
        refuseInbox("${callers.size} Hatch row item callbacks, ${callbacks.size} of them handing it the row model")
    }
    fun site(method: Method, read: Int) = InboxRowSite(method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString),
        method.returnType, read, (method.rowCode()[read] as OneRegisterInstruction).registerA, model)
    val builders = classesHolding(INBOX_SECTION_MARKER).filter { owner -> owner.methods.any { method ->
        method.rowCode().any { it.rowString() == INBOX_SECTION_MARKER }
    } }.flatMap { owner ->
        owner.methods.mapNotNull { method ->
            (optionalInboxRead(method, model) ?: assignedInboxRead(method, model) ?: inlinedMemberInboxRead(method, model))?.let { site(method, it) }
        }
    }
    val members = Fingerprint(filters = listOf(fieldAccess(type = model, opcode = Opcode.IGET_OBJECT))).matchAllOrNull().orEmpty()
        .map { it.originalMethod }.filter { !it.definingClass.startsWith(EXTENSION_ROOT) }.distinctBy { it.toString() }
        .mapNotNull { method -> memberInboxRead(method, model)?.let { site(method, it) } }
    val candidates = (builders + members).distinctBy { "${it.type}->${it.name}${it.parameters}" }
    return candidates.singleOrNull() ?: refuseInbox("${candidates.size} optional Hatch inbox row reads, not one")
}

/** Only the local optional row is filtered. The native list builder and its maps stay in charge. */
internal fun BytecodePatchContext.holdOptionalInboxRow(site: InboxRowSite) {
    val method = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && it.returnType == site.returnType && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    method.addInstructions(site.read + 1, """
        invoke-static/range { v${site.register} .. v${site.register} }, $INBOX_ROW
        move-result-object v${site.register}
        check-cast v${site.register}, ${site.model}
    """)
}

/**
 * 453's shape: the model is read into a local, a null or ineligible one skips to a common point, and
 * an eligible one is copied into the row local that starts out null and goes on to the sorted insertion.
 */
private fun assignedInboxRead(method: Method, model: String): Int? {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "Z" ||
        method.parameterTypes.size != 4 || method.parameterTypes.any { !it.startsWith("L") }) return null
    val code = method.rowCode()
    val read = code.indices.singleOrNull { code[it].opcode == Opcode.IGET_OBJECT && code[it].rowField()?.type == model } ?: return null
    if (code.indices.any { index -> code.rowTarget(index)?.let { it in read + 1..read + 4 } == true }) return null
    val register = (code[read] as OneRegisterInstruction).registerA
    val skip = code.rowTarget(read + 1) ?: return null
    val eligibility = code.getOrNull(read + 2) as? TwoRegisterInstruction ?: return null
    if (code[read + 1].opcode != Opcode.IF_EQZ || (code[read + 1] as OneRegisterInstruction).registerA != register ||
        code[read + 2].opcode != Opcode.IGET_BOOLEAN || eligibility.registerB != register ||
        code[read + 2].rowField()?.let { it.definingClass != model || it.type != "Z" } != false ||
        code.getOrNull(read + 3)?.opcode != Opcode.IF_EQZ || (code[read + 3] as OneRegisterInstruction).registerA != eligibility.registerA ||
        code.rowTarget(read + 3) != skip) return null
    val copy = (read + 4 until code.size).firstOrNull { index ->
        code[index].opcode in listOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) &&
            (code[index] as TwoRegisterInstruction).registerB == register
    } ?: return null
    val row = (code[copy] as TwoRegisterInstruction).registerA
    if (row == register || code.getOrNull(copy + 1)?.opcode !in listOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) ||
        code.rowTarget(copy + 1) != skip) return null
    // Between the eligibility test and the copy, every check either drops the row or keeps it, and the
    // model's local is never written over.
    for (index in read + 4 until copy) {
        val target = code.rowTarget(index)
        if (code[index].isConditionalBranchInstruction && target != skip && target != copy) return null
        if (code[index].opcode.setsRegister() && (code[index] as? OneRegisterInstruction)?.registerA in setOf(register, row)) return null
    }
    // The row local arrives here null on every path, so a dropped row adds nothing.
    val sources = reachingWrites(method, code, row, read)
    if (sources.isEmpty() || sources.any { (code.getOrNull(it) as? NarrowLiteralInstruction)?.narrowLiteral != 0 || code[it].opcode.setsWideRegister() }) return null
    val add = code.indices.singleOrNull { index ->
        code[index].opcode == Opcode.INVOKE_VIRTUAL &&
            code[index].rowMethod()?.toString() == "Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z" &&
            code[index].rowArguments().lastOrNull() == row
    } ?: return null
    // 454 lays the copy out after the insertion (LX/01NC;->A04 on 386014758 reads at 665 and guards
    // at 207), so the guard is anywhere outside the read-to-copy run.
    val insertionGuards = code.indices.filter { index ->
        index !in read..copy + 1 && index < add && code[index].opcode == Opcode.IF_EQZ &&
            (code[index] as OneRegisterInstruction).registerA == row && code.rowTarget(index)?.let { it > add } == true
    }
    return read.takeIf { insertionGuards.size == 1 }
}

private fun optionalInboxRead(method: Method, model: String): Int? {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "Z" ||
        method.parameterTypes.size != 4 || method.parameterTypes.any { !it.startsWith("L") }) return null
    val code = method.rowCode()
    val reads = code.indices.filter { code[it].opcode == Opcode.IGET_OBJECT && code[it].rowField()?.type == model }
    val read = reads.singleOrNull() ?: return null
    if (code.indices.any { index -> code.rowTarget(index)?.let { it in read + 1..read + 4 } == true }) return null
    val register = (code[read] as OneRegisterInstruction).registerA
    val skip = code.rowTarget(read + 1) ?: return null
    val nullMove = code.getOrNull(skip) as? TwoRegisterInstruction ?: return null
    val eligibility = code.getOrNull(read + 2) as? TwoRegisterInstruction ?: return null
    if (code.getOrNull(read + 1)?.opcode != Opcode.IF_EQZ || (code[read + 1] as OneRegisterInstruction).registerA != register ||
        code.getOrNull(read + 2)?.opcode != Opcode.IGET_BOOLEAN || eligibility.registerB != register ||
        code[read + 2].rowField()?.let { it.definingClass != model || it.type != "Z" } != false ||
        code.getOrNull(read + 3)?.opcode != Opcode.IF_NEZ || (code[read + 3] as OneRegisterInstruction).registerA != eligibility.registerA ||
        code.rowTarget(read + 3) != skip + 1 || code.getOrNull(read + 4)?.opcode !in listOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) ||
        code.rowTarget(read + 4) != skip || code[skip].opcode !in listOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) ||
        nullMove.registerA != register) return null
    // Every write of the native null source that reaches this optional read is a literal 0. 452 sets the
    // register to 0 early and reuses it on branches that never get here, so text order says nothing.
    val sources = reachingWrites(method, code, nullMove.registerB, read)
    if (sources.isEmpty() || sources.any { (code.getOrNull(it) as? NarrowLiteralInstruction)?.narrowLiteral != 0 || code[it].opcode.setsWideRegister() }) return null
    val adds = code.indices.filter { index ->
        code[index].opcode == Opcode.INVOKE_VIRTUAL &&
            code[index].rowMethod()?.toString() == "Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z" &&
            code[index].rowArguments().lastOrNull() == register
    }
    val add = adds.singleOrNull() ?: return null
    val insertionGuards = code.indices.filter { index ->
        index > read + 4 && index < add && code[index].opcode == Opcode.IF_EQZ &&
            (code[index] as OneRegisterInstruction).registerA == register && code.rowTarget(index)?.let { it > add } == true
    }
    if (insertionGuards.size != 1) return null
    return read
}

/**
 * 456's shape: the threads section keeps the model in a field of its own class and reads it in its
 * instance method building the rows (`LX/01PC;->A05` at 255 on 386214574). A null model or an
 * ineligible one goes to the one copy clearing the local with a null constant, and every null check
 * of that local before the sorted insertion skips past it, so a model the hook drops goes the native
 * null path.
 */
private fun BytecodePatchContext.memberInboxRead(method: Method, model: String): Int? {
    if (AccessFlags.STATIC.isSet(method.accessFlags)) return null
    val code = method.rowCode()
    val read = code.indices.singleOrNull { code[it].opcode == Opcode.IGET_OBJECT && code[it].rowField()?.type == model } ?: return null
    if (code[read].rowField()?.definingClass != method.definingClass) return null
    return clearedInboxRead(method, model, code, read)
}

/**
 * 459's 32-bit builds inline that row builder into the static builder holding [INBOX_SECTION_MARKER]
 * (`LX/029i;->A04` at 256 on 386513438, `LX/07DK;->A05` on 386513440), which casts its section argument to
 * the threads section before reading the model from that section's field, and outline the sorted
 * insertions into statics of the section handed the model (`LX/028d;->A03` and `A05` on 386513438).
 */
private fun BytecodePatchContext.inlinedMemberInboxRead(method: Method, model: String): Int? {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "Z" ||
        method.parameterTypes.size != 4 || method.parameterTypes.any { !it.startsWith("L") }) return null
    val code = method.rowCode()
    val read = code.indices.singleOrNull { code[it].opcode == Opcode.IGET_OBJECT && code[it].rowField()?.type == model } ?: return null
    val section = code[read].rowField()?.definingClass ?: return null
    val receiver = (code[read] as TwoRegisterInstruction).registerB
    if (code.none { it.opcode == Opcode.CHECK_CAST && it.rowReference() == section && (it as OneRegisterInstruction).registerA == receiver }) return null
    return clearedInboxRead(method, model, code, read)
}

/**
 * The read at [read] null-checks the model, tests its eligibility, and sends a missing or ineligible
 * one to the single copy that clears the local with a null constant. Every insertion of the local
 * (an add in place, or a call handing it to a helper that adds it) is skipped by a null check of it.
 */
private fun BytecodePatchContext.clearedInboxRead(method: Method, model: String, code: List<Instruction>, read: Int): Int? {
    if (code.indices.any { index -> code.rowTarget(index)?.let { it in read + 1..read + 3 } == true }) return null
    val register = (code[read] as OneRegisterInstruction).registerA
    val skip = code.rowTarget(read + 1) ?: return null
    val eligibility = code.getOrNull(read + 2) as? TwoRegisterInstruction ?: return null
    val clear = code.getOrNull(skip) as? TwoRegisterInstruction ?: return null
    if (code[read + 1].opcode != Opcode.IF_EQZ || (code[read + 1] as OneRegisterInstruction).registerA != register ||
        code[read + 2].opcode != Opcode.IGET_BOOLEAN || eligibility.registerB != register ||
        code[read + 2].rowField()?.let { it.definingClass != model || it.type != "Z" } != false ||
        code.getOrNull(read + 3)?.opcode != Opcode.IF_EQZ || (code[read + 3] as OneRegisterInstruction).registerA != eligibility.registerA ||
        code.rowTarget(read + 3) != skip ||
        code[skip].opcode !in listOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) || clear.registerA != register) return null
    val sources = reachingWrites(method, code, clear.registerB, skip)
    if (sources.isEmpty() || sources.any { (code.getOrNull(it) as? NarrowLiteralInstruction)?.narrowLiteral != 0 || code[it].opcode.setsWideRegister() }) return null
    // 386513438 hands the model to two statics adding it (028d.A03 at 377 and A05 at 382), each skipped
    // by the null check at 363; its arm64 sibling adds it in place at 418 and through 07Cu.A02 at 385.
    val insertions = code.indices.filter { index ->
        val arguments = code[index].rowArguments()
        code[index].opcode == Opcode.INVOKE_VIRTUAL && code[index].rowMethod()?.toString() == COLLECTION_ADD && arguments.lastOrNull() == register ||
            arguments.indexOf(register).let { at -> at >= 0 && code[index].rowMethod()?.let { addsArgument(it, at, arguments.size) } == true }
    }
    // 386214574 guards its one insertion twice (374 and 392), each going past it at 421. Its other test
    // of the local (if-nez at 112) only decides whether any banner shows.
    val guarded = insertions.all { insertion ->
        code.indices.any { index ->
            index !in read..read + 3 && index < insertion && code[index].opcode == Opcode.IF_EQZ &&
                (code[index] as OneRegisterInstruction).registerA == register && code.rowTarget(index)?.let { it > insertion } == true
        }
    }
    return read.takeIf { insertions.isNotEmpty() && guarded }
}

/**
 * Whether [call]'s own code adds the argument handed over in place [at] of [count] argument registers
 * to a collection. The registers a call hands over map in order onto the callee's last ones.
 */
private fun BytecodePatchContext.addsArgument(call: MethodReference, at: Int, count: Int): Boolean {
    val callee = classDefByOrNull(call.definingClass)?.methods?.firstOrNull { method ->
        method.name == call.name && method.returnType == call.returnType &&
            method.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    } ?: return false
    val parameter = (callee.implementation?.registerCount ?: return false) - count + at
    return callee.rowCode().any { instruction ->
        instruction.opcode == Opcode.INVOKE_VIRTUAL && instruction.rowMethod()?.toString() == COLLECTION_ADD &&
            instruction.rowArguments().lastOrNull() == parameter
    }
}

private const val COLLECTION_ADD = "Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z"

/** Whether [register] is cast to [model] here, or copied from a register that is. */
private fun List<Instruction>.castsToModel(register: Int, model: String): Boolean {
    fun cast(target: Int) = any { it.opcode == Opcode.CHECK_CAST && it.rowReference() == model && (it as OneRegisterInstruction).registerA == target }
    return cast(register) || any { move ->
        move.opcode in listOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) &&
            (move as TwoRegisterInstruction).registerA == register && cast(move.registerB)
    }
}

private fun Method.rowCode(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Instruction.rowReference(): String? = (this as? ReferenceInstruction)?.reference?.toString()
private fun Instruction.rowString(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string
private fun Instruction.rowField(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
private fun Instruction.rowMethod(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.rowArguments(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun List<Instruction>.rowTarget(index: Int): Int? {
    val branch = getOrNull(index) as? OffsetInstruction ?: return null
    val address = take(index).sumOf { it.codeUnits } + branch.codeOffset
    var current = 0
    for (candidate in indices) {
        if (current == address) return candidate
        current += this[candidate].codeUnits
    }
    return null
}

private fun refuseInbox(detail: String): Nothing = throw PatchException("Hide Meta AI: $detail")
