/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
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
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation


private val INSTANCE_WRITES = setOf(
    Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
)

/**
 * Where a model keeps one field from 458 on: [holder] is the model's own field holding the object
 * the values sit in, [value] that object's field for this one, [keyIndex] the step of [refresh]
 * that loads the field's hash (or, where the hash was loaded for a compare first, the case's first
 * step after it) and [writeIndex] the one that writes it, a store or a call of the holder's own setter.
 */
internal class HeldField(val holder: FieldReference, val value: FieldReference, val refresh: Method, val keyIndex: Int, val writeIndex: Int) {
    /** The types the case names between its hash and its write: the tree class it asks for, the casts. */
    val caseTypes: List<String>
        get() = refresh.implementation!!.instructions.toList().subList(keyIndex, writeIndex)
            .mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }.distinct()
}

private fun Instruction.literal(): Int? =
    if (opcode == Opcode.CONST || opcode == Opcode.CONST_16 || opcode == Opcode.CONST_HIGH16 || opcode == Opcode.CONST_4) {
        (this as NarrowLiteralInstruction).narrowLiteral
    } else {
        null
    }

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
private fun Instruction.asksTree(): Boolean = methodRef()?.let { it.definingClass == LIVE_TREE && it.name.endsWith("ByHashCode") } == true

/**
 * The field [field] of the model [type] as 458 keeps it, or null when the model reads it some other
 * way. Up to 457 a model answered each field with a getter that read it from the server's tree by
 * the Java hash of its name. 458 dropped those getters: a static refresh taking the model and an
 * int array copies the tree into a holder object, one case per field, each asking the model's
 * LiveTreeJNI for the hash and writing the answer into one of the holder's fields, and Instagram
 * reads the holder's field straight. This finds the case that asks for the field's hash, the
 * holder field the case reads off the model just before it, and the case's write into the holder.
 * 460's armeabi-v7a refresh hands the value to the holder's setter for that field instead of storing
 * it (08aH.A09 calls 009H.ABf for a post's ad details on 386614098), so the setter names the field.
 * Two cases for one hash, or one whose write isn't found, answer null.
 */
internal fun BytecodePatchContext.heldField(type: String, field: String): HeldField? =
    classDefByOrNull(type)?.let { heldFieldIn(it, field, ::classDefByOrNull) }

/**
 * [heldField] read off the model's class itself, for code that has the class but no patch context.
 * [classOf] answers the holder's class, whose setters say which field they store.
 */
internal fun heldFieldIn(model: ClassDef, field: String, classOf: (String) -> ClassDef?): HeldField? =
    refreshMethods(model.type, model.methods).flatMap { heldCases(model.type, field, it, classOf) }.singleOrNull()

private fun Method.isRefresh(type: String) = AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
    parameterTypes.map(CharSequence::toString) == listOf(type, "[I")

private fun Method.isRefreshPart(type: String) = AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
    parameterTypes.map(CharSequence::toString) == listOf(type, "I")

/**
 * The model's refresh and the parts it hands cases to. 459's arm64 build keeps every case in the
 * refresh itself (06ym.A05 on 386513489), while its armeabi-v7a and x86 builds split the switch:
 * the refresh (08hd.A0O on 386513438, 06zq.A0M on 386513440) hands the cases it doesn't hold to a
 * static part taking the model and the field's hash (08hd.A0F), which passes what it doesn't hold
 * on to the next (A0G, A0H, A0I). Only the parts the refresh reaches that way count, in the order
 * they're reached.
 */
private fun <M : Method> refreshMethods(type: String, methods: Iterable<M>): List<M> {
    val parts = methods.filter { it.isRefreshPart(type) }.associateBy { it.name }
    val found = methods.filter { it.isRefresh(type) }.toMutableList()
    var at = 0
    while (at < found.size) {
        found[at++].implementation?.instructions?.forEach { step ->
            val call = step.methodRef() ?: return@forEach
            if (step.opcode != Opcode.INVOKE_STATIC && step.opcode != Opcode.INVOKE_STATIC_RANGE) return@forEach
            if (call.definingClass != type || call.returnType != "V") return@forEach
            if (call.parameterTypes.map(CharSequence::toString) != listOf(type, "I")) return@forEach
            val part = parts[call.name] ?: return@forEach
            if (found.none { it.name == part.name }) found += part
        }
    }
    return found
}

/**
 * Every case of [refresh] that asks the tree for [field]'s hash and writes the answer into the holder.
 * Most cases read the holder and the tree, load the hash and ask with it. 459's armeabi-v7a parts also
 * load a hash once to compare it with the one they were handed and then ask the tree with that same
 * register, past an if-ne leaving the case (08hd.A0F's is_ayf_media on 386513438) or where an if-eq
 * jumps to it (its 0xa4184cb4 case), reading the holder in between: [comparedCase] finds those.
 */
private fun heldCases(type: String, field: String, refresh: Method, classOf: (String) -> ClassDef?): List<HeldField> {
    val key = field.hashCode()
    val code = refresh.implementation?.instructions?.toList() ?: return emptyList()
    val addresses = code.runningFold(0) { address, step -> address + step.codeUnits }
    return code.indices.filter { code[it].literal() == key }.mapNotNull { at ->
        val keyRegister = (code[at] as OneRegisterInstruction).registerA
        val compared = comparedCase(code, addresses, at, keyRegister)
        val start = compared ?: (at + 1)
        val ask = (start..minOf(start + 2, code.lastIndex)).firstOrNull { index ->
            code[index].asksTree() && (code[index] as? FiveRegisterInstruction)?.registerD == keyRegister
        } ?: return@mapNotNull null
        if (compared != null && (start until ask).any { code[it].writesRegister(keyRegister) }) return@mapNotNull null
        val holderSteps = if (compared != null) start until ask else maxOf(0, at - 4) until at
        val holder = holderSteps.map { code[it] }.lastOrNull { step ->
            step.opcode == Opcode.IGET_OBJECT && step.fieldRef()?.let { it.definingClass == type && it.type != LIVE_TREE } == true
        }?.fieldRef() ?: return@mapNotNull null
        val (write, value) = (ask + 1..code.lastIndex).asSequence().takeWhile { !code[it].asksTree() }
            .firstNotNullOfOrNull { index -> code[index].fieldStoredIn(holder.type, classOf)?.let { index to it } }
            ?: return@mapNotNull null
        HeldField(holder, value, refresh, compared ?: at, write)
    }.distinctBy { it.writeIndex }
}

/** The field of [holder] this step stores into, itself or through one of [holder]'s own setters, or null when it does neither. */
private fun Instruction.fieldStoredIn(holder: String, classOf: (String) -> ClassDef?): FieldReference? {
    if (opcode in INSTANCE_WRITES) return fieldRef()?.takeIf { it.definingClass == holder }
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val call = methodRef()?.takeIf { it.definingClass == holder && it.returnType == "V" && it.parameterTypes.size == 1 } ?: return null
    return classOf(holder)?.methods?.singleOrNull { method ->
        method.name == call.name && method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    }?.fieldItSets()
}

/** The field this setter stores its one parameter into, or null when it does anything else besides. */
private fun Method.fieldItSets(): FieldReference? {
    if (AccessFlags.STATIC.isSet(accessFlags)) return null
    val body = implementation ?: return null
    val code = body.instructions.toList()
    if (code.size != 2 || code[0].opcode !in INSTANCE_WRITES || code[1].opcode != Opcode.RETURN_VOID) return null
    val parameter = body.registerCount - if (parameterTypes.single().toString() in setOf("J", "D")) 2 else 1
    val store = code[0] as TwoRegisterInstruction
    if (store.registerA != parameter || store.registerB != parameter - 1) return null
    return code[0].fieldRef()?.takeIf { it.definingClass == definingClass }
}

/** The register of the object this write puts in the holder, whichever way it writes, or null when it's a primitive. */
private fun Instruction.objectWritten(): Int? {
    val call = methodRef() ?: return if (opcode == Opcode.IPUT_OBJECT) (this as TwoRegisterInstruction).registerA else null
    if (call.parameterTypes.single().first() !in "L[") return null
    return if (this is RegisterRangeInstruction) startRegister + 1 else (this as FiveRegisterInstruction).registerD
}

/**
 * Where the case reading the hash loaded at [at] into [key] starts when the step right after the load
 * compares [key] with another register: the step after an if-ne, or an if-eq's target. Null when that
 * step isn't such a compare, so the case is read the usual way.
 */
private fun comparedCase(code: List<Instruction>, addresses: List<Int>, at: Int, key: Int): Int? {
    val compare = code.getOrNull(at + 1) as? TwoRegisterInstruction ?: return null
    if (compare.opcode != Opcode.IF_NE && compare.opcode != Opcode.IF_EQ) return null
    if (compare.registerA != key && compare.registerB != key) return null
    if (compare.opcode == Opcode.IF_NE) return (at + 2).takeIf { it <= code.lastIndex }
    val target = addresses[at + 1] + (compare as OffsetInstruction).codeOffset
    return addresses.indexOf(target).takeIf { it in code.indices }
}

/** Whether this step writes [register], or the wide pair starting one below it. */
private fun Instruction.writesRegister(register: Int): Boolean {
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return (opcode.setsRegister() && written == register) || (opcode.setsWideRegister() && written + 1 == register)
}

/**
 * Passes the value the refresh writes into the held [field] of [type] through [call], a static
 * method taking the field's object type and answering it, so everything that reads the holder
 * reads what [call] answers. The case is found again in the method as it is now, since other
 * hooks in the same refresh move its steps. Answers false, changing nothing, when there isn't
 * exactly one such case or its write isn't of an object.
 */
internal fun BytecodePatchContext.filterHeldWrite(type: String, field: String, call: String): Boolean {
    val refresh = refreshMethods(type, mutableClassDefBy(type).methods)
    val cases = refresh.flatMap { method -> heldCases(type, field, method, ::classDefByOrNull).map { method to it } }
    val (method, held) = cases.singleOrNull() ?: return false
    val value = method.implementation!!.instructions.elementAt(held.writeIndex).objectWritten() ?: return false
    method.addInstructionsAtControlFlowLabel(
        held.writeIndex,
        listOf("invoke-static/range { v$value .. v$value }, $call", "move-result-object v$value").joinToString("\n"),
    )
    return true
}

/**
 * Whether [method] asks the model for what [getter] answers: it calls [getter], or, where [getter]
 * is one [heldGetter] wrote for a 458 held field, it reads that field off the holder straight, as
 * Instagram's own code does there (06Wz.A0L reads 05uN.A09's A8I, the carousel's pages, on 386421780).
 */
internal fun BytecodePatchContext.asksModelField(method: Method, getter: Method): Boolean {
    val code = method.implementation?.instructions ?: return false
    if (code.any { step ->
            (step as? ReferenceInstruction)?.reference.let { it is MethodReference && it.definingClass == getter.definingClass &&
                it.name == getter.name && it.returnType == getter.returnType && it.parameterTypes.isEmpty() }
        }
    ) return true
    if (!getter.name.startsWith(HELD_GETTER_PREFIX)) return false
    val held = heldField(getter.definingClass, getter.name.removePrefix(HELD_GETTER_PREFIX)) ?: return false
    return code.any { step -> (step as? ReferenceInstruction)?.reference.let { it is FieldReference && it == held.value } }
}

/** What [heldGetter] names its getters with, ahead of the field's name. */
internal const val HELD_GETTER_PREFIX = "hush\$"

/** The box for a primitive held value, keyed by its type. */
private val BOXES = mapOf(
    "Z" to "Ljava/lang/Boolean;", "I" to "Ljava/lang/Integer;", "J" to "Ljava/lang/Long;", "D" to "Ljava/lang/Double;",
    "F" to "Ljava/lang/Float;",
)

/**
 * A public getter on [type] answering [answers] (or the held object's own type when that's null) for the held [field], written the first time a patch
 * asks for it and reused after that, or null when the model doesn't hold the field ([heldField]) or
 * holds it as another type. Its body loads the field's hash first, so it reads like the getter 457
 * had to anything that looks for one by the hash, then reads the holder the way Instagram's own code
 * does, boxing a primitive into [answers] when that's its box.
 */
internal fun BytecodePatchContext.heldGetter(type: String, field: String, answers: String? = null): Method? {
    val held = heldField(type, field) ?: return null
    val stored = held.value.type
    val returns = answers ?: stored.takeIf { it.startsWith("L") || it.startsWith("[") } ?: return null
    val boxed = BOXES[stored]
    if (stored != returns && boxed != returns) return null
    val name = "$HELD_GETTER_PREFIX$field"
    val owner = mutableClassDefBy(type)
    owner.methods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }?.let { return it }
    val wide = stored == "J" || stored == "D"
    val read = when {
        stored.startsWith("L") || stored.startsWith("[") -> "iget-object v0, v0, ${held.value}"
        stored == "Z" -> "iget-boolean v0, v0, ${held.value}"
        wide -> "iget-wide v0, v0, ${held.value}"
        else -> "iget v0, v0, ${held.value}"
    }
    val box = if (stored != returns) "invoke-static {${if (wide) "v0, v1" else "v0"}}, $boxed->valueOf($stored)$boxed\nmove-result-object v0" else ""
    val getter = ImmutableMethod(type, name, emptyList(), returns, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
        null, null, ImmutableMethodImplementation(3, emptyList(), null, null)).toMutable()
    getter.addInstructions(0, listOf(
        "const v0, ${field.hashCode()}",
        "iget-object v0, p0, ${held.holder}",
        read,
        box,
        "return-object v0",
    ).filter { it.isNotEmpty() }.joinToString("\n"))
    owner.methods.add(getter)
    patchLog.fine("model field $field of $type read from ${held.holder.name}.${held.value.name} by $name")
    return getter
}

/**
 * A public getter on [type] for the object field [value] of its [holder], named after [name], written
 * the first time a patch asks and reused after that. For a held field a patch found in Instagram's own
 * code rather than by its server name, which [heldGetter] needs.
 */
internal fun BytecodePatchContext.holderGetter(type: String, name: String, holder: FieldReference, value: FieldReference): Method {
    val getter = "$HELD_GETTER_PREFIX$name"
    val owner = mutableClassDefBy(type)
    owner.methods.firstOrNull { it.name == getter && it.parameterTypes.isEmpty() && it.returnType == value.type }?.let { return it }
    val method = ImmutableMethod(type, getter, emptyList(), value.type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
        null, null, ImmutableMethodImplementation(2, emptyList(), null, null)).toMutable()
    method.addInstructions(0, "iget-object v0, p0, $holder\niget-object v0, v0, $value\nreturn-object v0")
    owner.methods.add(method)
    return method
}
