/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.metaai

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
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

internal const val INBOX_ROW = "$EXTENSION_PACKAGE/metaai/MetaAi;->inboxRow(Ljava/lang/Object;)Ljava/lang/Object;"

/**
 * The trace name the Hatch row's renderer loads (`LX/0pTA;->A00` on 386614099), the one method
 * loading it. Its item callbacks hold no Compose source markers.
 */
internal const val INBOX_ROW_NAME = "HatchInboxRow"
internal const val INBOX_SECTION_MARKER = "No section generator found for section type "

internal class InboxRowSite(val type: String, val name: String, val parameters: List<String>, val returnType: String,
                            val read: Int, val register: Int, val model: String)

/**
 * The renderer loading [INBOX_ROW_NAME] names the Hatch model without naming a renamed class, and
 * every method calling it casts its row argument to that model. The threads section's own row
 * builder reads that model from a field into a local, checks null, and drops an ineligible model
 * through the same null path (see [memberInboxRead]). Later, null branches skip only the sorted
 * Hatch insertion. Discover and validate all of this before changing any method, registration or
 * model state.
 */
internal fun findOptionalInboxRow(): InboxRowSite {
    val renderers = classesLoadingString(INBOX_ROW_NAME).sortedBy { it.type }.flatMap { it.methods }.filter { method ->
        val parameters = method.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && parameters.size == 6 &&
            parameters.take(4).all { it.startsWith("L") } && parameters.takeLast(2) == listOf("I", "I") &&
            loadsString(method, INBOX_ROW_NAME)
    }
    val renderer = renderers.singleOrNull() ?: refuseInbox("${renderers.size} Hatch row renderers, not one")
    val model = renderer.parameterTypes[3].toString()
    // The renderer is called from two item lambdas (0zsn.invoke and 07Wr.A00 on 386614099), the second
    // moving the cast row into the argument's register; each has to hand it the model.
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
    val candidates = Fingerprint(filters = listOf(fieldAccess(type = model, opcode = Opcode.IGET_OBJECT))).matchAllOrNull().orEmpty()
        .map { it.originalMethod }.filter { !it.definingClass.startsWith(EXTENSION_ROOT) }.distinctBy { it.toString() }
        .mapNotNull { method -> memberInboxRead(method, model)?.let { site(method, it) } }
    return candidates.singleOrNull() ?: refuseInbox("${candidates.size} optional Hatch inbox row reads, not one")
}

/** Only the local optional row is filtered. The native list builder and its maps stay in charge. */
internal fun holdOptionalInboxRow(site: InboxRowSite) {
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
 * The threads section keeps the model in a field of its own class and reads it in its instance
 * method building the rows (`LX/07MK;->A05` at 250 on 386614099). A null model or an ineligible one
 * goes to the one copy clearing the local with a null constant, and every null check of that local
 * before the sorted insertion skips past it, so a model the hook drops goes the native null path.
 */
private fun memberInboxRead(method: Method, model: String): Int? {
    if (AccessFlags.STATIC.isSet(method.accessFlags)) return null
    val code = method.rowCode()
    val read = code.indices.singleOrNull { code[it].opcode == Opcode.IGET_OBJECT && code[it].rowField()?.type == model } ?: return null
    if (code[read].rowField()?.definingClass != method.definingClass) return null
    return clearedInboxRead(method, model, code, read)
}

/**
 * The read at [read] null-checks the model, tests its eligibility, and sends a missing or ineligible
 * one to the single copy that clears the local with a null constant. Every insertion of the local
 * (an add in place, or a call handing it to a helper that adds it) is skipped by a null check of it.
 */
private fun clearedInboxRead(method: Method, model: String, code: List<Instruction>, read: Int): Int? {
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
    // 386614099 hands the model to A02, which adds it, at 383 and adds it in place at 416.
    val insertions = code.indices.filter { index ->
        val arguments = code[index].rowArguments()
        code[index].opcode == Opcode.INVOKE_VIRTUAL && code[index].rowMethod()?.toString() == COLLECTION_ADD && arguments.lastOrNull() == register ||
            arguments.indexOf(register).let { at -> at >= 0 && code[index].rowMethod()?.let { addsArgument(it, at, arguments.size) } == true }
    }
    // 386614099 guards both at 369, going past them to 491, and the add again at 387, going to 424.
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
private fun addsArgument(call: MethodReference, at: Int, count: Int): Boolean {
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
