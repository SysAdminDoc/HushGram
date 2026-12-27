/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 *
 * Built on SysAdminDoc/hushfeed (GPL-3.0).
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import java.util.BitSet

/** The package of the Instagram extension, as a smali descriptor prefix. */
internal const val EXTENSION_PACKAGE = "Lapp/hushgram/extension/instagram"

/** Which patches this build carries. See the class's own comment. */
internal const val SETTINGS_STATUS = "$EXTENSION_PACKAGE/settings/SettingsStatus;"

/**
 * Rewrites `SettingsStatus.[name]()` to answer true, so the extension acts for this patch and the
 * settings screen shows its switch. Call it from the feature patch's execute block; the patch must
 * depend on the Instagram extension patch, which is what merges `SettingsStatus` into the APK.
 */
internal fun enableStatus(name: String) {
    val method = statusMethod(name)
    method.returnEarly(true)
}

/**
 * Throws naming [name] unless `SettingsStatus` has a boolean method of that name, the same check
 * [enableStatus] makes. A patch whose own find phase changes bytecode before it calls [enableStatus]
 * should call this first, so a missing method refuses before anything is mutated rather than after,
 * through [enableStatus], once the patch's own hooks are already in.
 */
internal fun requireStatusMethod(name: String) {
    statusMethod(name)
}

/**
 * Rewrites the status() of [type], a family a feature registers from its own folder (a subclass of
 * the extension's settings/RegisteredFamily), to answer true: [enableStatus] for a family that has no
 * SettingsStatus method. The patch must depend on the Instagram extension patch, like enableStatus.
 */
internal fun enableFeatureStatus(type: String) {
    val method = mutableClassDefBy(type).methods.singleOrNull {
        it.name == "status" && it.returnType == "Z" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("$type has no boolean status() of its own")
    method.returnEarly(true)
}

private fun statusMethod(name: String): MutableMethod =
    mutableClassDefBy(SETTINGS_STATUS).methods.singleOrNull {
        it.name == name && it.returnType == "Z" && it.parameterTypes.isEmpty()
    } ?: throw PatchException("SettingsStatus has no boolean method $name()")

/** Stamp the input-derived coverage into the same APK that holds the family status. */
internal fun writeTargetCoverage(name: String, coverage: TargetCoverage) {
    val method = mutableClassDefBy(SETTINGS_STATUS).methods.singleOrNull {
        it.name == "${name}Coverage" && it.returnType == "Ljava/lang/String;" &&
            it.parameterTypes.isEmpty() && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("SettingsStatus has no coverage method $name()")
    method.returnEarly(coverage.encode())
}

/** How many registers a parameter of this type takes: two for a long or a double. */
private fun CharSequence.width(): Int = if (toString() == "J" || toString() == "D") 2 else 1

/**
 * The `p` register holding declared parameter [index], counting `this` on an instance method and
 * two registers for each wide parameter before it.
 */
internal fun Method.parameterRegister(index: Int): String {
    require(index in parameterTypes.indices) { "$definingClass->$name has no parameter $index" }
    val self = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return "p" + (self + parameterTypes.take(index).sumOf { it.width() })
}

/** The `v` number of the register holding declared parameter [index]: [parameterRegister] past the locals. */
internal fun Method.parameterRegisterNumber(index: Int): Int =
    localRegisterCount() + parameterRegister(index).removePrefix("p").toInt()

/**
 * Throws naming [what] unless declared parameter [parameterIndex] is still in its own register at
 * each instruction of [readAt], where a hook reads it. Instagram's code reuses a parameter's
 * register once it's done with the parameter, `this` included, so a hook reading one further down
 * could get whatever went there instead, and would still verify when that's an object too. Any
 * write to the register from which one of [readAt] can be reached, along a branch, a switch or an
 * exception handler, is refused.
 */
internal fun Method.requireParameterIntact(what: String, parameterIndex: Int, readAt: Collection<Int>) {
    val register = parameterRegisterNumber(parameterIndex)
    val registers = if (parameterTypes[parameterIndex].width() == 2) setOf(register, register + 1) else setOf(register)
    requireEntryValueAt(what, "parameter $parameterIndex (v$register)", registers, readAt)
}

/**
 * A register holding declared object parameter [parameterIndex]'s entry value at instruction [at] on
 * every path there: the parameter's own register while nothing has written it, or else a plain copy
 * of it (459's Redex copies a parameter to a local at the top and reuses the parameter's register)
 * that nothing has written since. Throws naming [what] when no register is sure to hold it.
 */
internal fun Method.parameterHeldAt(what: String, parameterIndex: Int, at: Int): Int {
    val register = parameterRegisterNumber(parameterIndex)
    if (parameterTypes[parameterIndex].width() == 2) {
        throw PatchException("$what: $definingClass->$name takes a wide parameter $parameterIndex, not an object")
    }
    val flow = ControlFlow.of(this)
    val code = flow.instructions
    val copies = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)
    // Registers sure to hold the entry value before each instruction; null where no path reaches yet.
    val before = arrayOfNulls<BitSet>(code.size)
    before[0] = BitSet().apply { set(register) }
    val pending = ArrayDeque<Int>().apply { add(0) }
    fun merge(into: Int, state: BitSet) {
        val old = before[into]
        if (old == null) {
            before[into] = state.clone() as BitSet
            pending += into
        } else {
            val merged = old.clone() as BitSet
            merged.and(state)
            if (merged != old) {
                before[into] = merged
                pending += into
            }
        }
    }
    while (pending.isNotEmpty()) {
        val index = pending.removeFirst()
        val state = before[index]!!
        val instruction = code[index]
        val after = state.clone() as BitSet
        val destination = (instruction as? OneRegisterInstruction)?.registerA
        if (instruction.opcode in copies) {
            val copy = instruction as TwoRegisterInstruction
            if (state[copy.registerB]) after.set(copy.registerA) else after.clear(copy.registerA)
        } else if (instruction.opcode.setsRegister() && destination != null && instruction.opcode != Opcode.CHECK_CAST) {
            after.clear(destination)
            if (instruction.opcode.setsWideRegister()) after.clear(destination + 1)
        }
        flow.normal[index].forEach { merge(it, after) }
        // A throw from the instruction leaves its write undone, but the copy may not have happened either.
        val thrown = state.clone() as BitSet
        thrown.and(after)
        flow.exceptional[index].forEach { merge(it, thrown) }
    }
    val held = before.getOrNull(at) ?: throw PatchException("$what: $definingClass->$name never reaches instruction $at")
    if (held[register]) return register
    return held.nextSetBit(0).takeIf { it >= 0 } ?: throw PatchException(
        "$what: $definingClass->$name keeps parameter $parameterIndex (v$register) in no register sure to hold it at instruction $at",
    )
}

/** [requireParameterIntact] for `this`, which an instance method keeps in the register past its locals. */
internal fun Method.requireThisIntact(what: String, readAt: Collection<Int>) {
    if (AccessFlags.STATIC.isSet(accessFlags)) {
        throw PatchException("$what: $definingClass->$name is static, so it has no this for the hook to read")
    }
    val register = localRegisterCount()
    requireEntryValueAt(what, "this (v$register)", setOf(register), readAt)
}

/** Throws unless nothing that can run before one of [readAt] writes any of [registers], which hold [held] on entry. */
private fun Method.requireEntryValueAt(what: String, held: String, registers: Set<Int>, readAt: Collection<Int>) {
    val flow = ControlFlow.of(this)
    val writes = flow.instructions.indices.filter { index ->
        val instruction = flow.instructions[index]
        val destination = (instruction as? OneRegisterInstruction)?.registerA
        instruction.opcode.setsRegister() && destination != null &&
            (destination in registers || (instruction.opcode.setsWideRegister() && destination + 1 in registers))
    }
    // A write takes effect on its normal successors; a throw from it leaves the old value.
    val reached = BitSet()
    val pending = ArrayDeque<Int>()
    fun visit(next: List<Int>) = next.forEach { if (!reached[it]) { reached.set(it); pending += it } }
    writes.forEach { visit(flow.normal[it]) }
    while (pending.isNotEmpty()) {
        val at = pending.removeFirst()
        visit(flow.normal[at])
        visit(flow.exceptional[at])
    }
    val spoiled = readAt.filter { reached[it] }.sorted()
    if (spoiled.isNotEmpty()) {
        throw PatchException(
            "$what: $definingClass->$name writes over $held at instruction(s) " +
                "${writes.joinToString()}, before instruction(s) ${spoiled.joinToString()} where the hook reads it",
        )
    }
}

/**
 * The instructions something jumps to: a branch's or a goto's target, a switch's arms and the
 * handlers of a try block. Code put in front of one of them with `addInstructions` is skipped by
 * the jump, which keeps its label on the instruction it went to.
 */
internal fun Method.jumpTargets(): Set<Int> {
    val flow = ControlFlow.of(this)
    val targets = sortedSetOf<Int>()
    flow.instructions.forEachIndexed { at, instruction ->
        val next = flow.normal[at]
        when {
            // The arms come first, then the fall through when there is an instruction after it.
            instruction.opcode == Opcode.PACKED_SWITCH || instruction.opcode == Opcode.SPARSE_SWITCH ->
                targets += if (at + 1 < flow.instructions.size) next.dropLast(1) else next
            instruction.opcode == Opcode.FILL_ARRAY_DATA -> {}
            // A branch's or a goto's target comes first.
            instruction is OffsetInstruction -> next.firstOrNull()?.let { targets += it }
        }
        targets += flow.exceptional[at]
    }
    return targets
}

/** How many of the method's registers are locals rather than parameters. */
internal fun Method.localRegisterCount(): Int {
    val implementation = implementation
        ?: throw PatchException("$definingClass->$name has no body")
    val self = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return implementation.registerCount - self - parameterTypes.sumOf { it.width() }
}

/**
 * Throws unless the method has at least [count] locals, which is what an injection at index 0 may
 * borrow: no local holds anything before the method's own first instruction runs. Code going in
 * further down borrows through [freeLocalsAt] or [requireFreeAt] instead.
 */
internal fun MutableMethod.requireLocals(what: String, count: Int) {
    val locals = localRegisterCount()
    if (locals < count) {
        throw PatchException("$what: $definingClass->$name has $locals local register(s), needs $count")
    }
}

/**
 * The registers code put in front of instruction [index] must leave alone, by
 * [RegisterLiveness]: whatever a path from [index] reads before writing it, and the same from
 * each of [targets], the instructions the code can jump to instead of falling through.
 *
 * The code also lands in try blocks. dexlib2 keeps a block's labels on the instructions they were
 * on, so code put in front of the first instruction after a block's range falls inside that block,
 * and the handlers of the instruction before [index] count as well. Code in front of a block's
 * first instruction falls outside it; [RegisterLiveness] counts that block's handlers all the same,
 * which only makes the answer stricter.
 */
internal fun Method.liveAcrossInjection(index: Int, targets: Collection<Int> = emptyList()): Set<Int> {
    val liveness = RegisterLiveness.of(this)
    val live = liveness.liveInto(index).toMutableSet()
    targets.forEach { live += liveness.liveInto(it) }
    if (index > 0) ControlFlow.of(this).exceptional[index - 1].forEach { live += liveness.liveInto(it) }
    return live
}

/**
 * The lowest [count] locals, v[highest] or below, that code put in front of instruction [index] may
 * write without changing what the method goes on to read: no parameter, nothing
 * [liveAcrossInjection] finds live, and none of [except], registers the code itself reads after
 * writing one it borrows. Throws naming [what] when there aren't that many.
 *
 * @param highest the highest register the code's operands can name, v15 for an `invoke` or an
 *        `iget`, v255 for a `move-result` or an `if-eqz`
 */
internal fun Method.freeLocalsAt(
    what: String,
    index: Int,
    count: Int,
    targets: Collection<Int> = emptyList(),
    highest: Int = 15,
    except: Collection<Int> = emptyList(),
): List<Int> {
    val live = liveAcrossInjection(index, targets)
    val free = (0 until minOf(localRegisterCount(), highest + 1)).filter { it !in live && it !in except }
    if (free.size < count) {
        throw PatchException(
            "$what: $definingClass->$name has ${free.size} local register(s) up to v$highest that nothing reads " +
                "after instruction $index, needs $count",
        )
    }
    return free.take(count)
}

/**
 * Throws naming [what] unless each of [borrowed], the registers code put in front of instruction
 * [index] writes, is a local that [liveAcrossInjection] finds nothing reading afterwards. A value
 * still wanted there would be replaced without a word: the injected code verifies, and so does the
 * method, as long as the new value is of the same kind.
 */
internal fun Method.requireFreeAt(
    what: String,
    index: Int,
    borrowed: Collection<Int>,
    targets: Collection<Int> = emptyList(),
) {
    val locals = localRegisterCount()
    val parameters = borrowed.filter { it >= locals }.sorted()
    if (parameters.isNotEmpty()) {
        throw PatchException(
            "$what: $definingClass->$name keeps a parameter in ${parameters.joinToString { "v$it" }}, " +
                "which the hook at instruction $index can't borrow",
        )
    }
    val live = liveAcrossInjection(index, targets).filter { it in borrowed }.sorted()
    if (live.isNotEmpty()) {
        throw PatchException(
            "$what: $definingClass->$name still reads ${live.joinToString { "v$it" }} after instruction $index, " +
                "so the hook there can't borrow ${if (live.size == 1) "it" else "them"}",
        )
    }
}
