/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Hide suggested posts"

internal const val PRODUCT_TAGS = "$EXTENSION_PACKAGE/feed/ProductTags;"
internal const val PRODUCT_TAG_INDICATOR = "$PRODUCT_TAGS->indicator(I)I"

/** The name Instagram gives the indicator of a post with products tagged in it, its shopping bag. */
internal const val PRODUCTS = "PRODUCTS"

/** Another indicator's name. With [PRODUCTS] it picks the indicator enum out of the app. */
internal const val SHOPPING_ADS = "SHOPPING_ADS"

/**
 * One branch deciding whether a post's products get the indicator: its index [at] and the register
 * holding the check's answer it branches on.
 */
internal class ProductTagBranch(val at: Int, val register: Int)

/**
 * The product indicator's checks, found: the method picking a post's indicator and each branch on
 * whether the post's products get it, in code order. [write] hands each answer to
 * ProductTags.indicator on its way to its branch.
 */
internal class ProductTagIndicator(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val branches: List<ProductTagBranch>,
) {
    fun write(context: BytecodePatchContext) {
        val method = context.mutableClassDefBy(type).methods.single {
            it.name == name && it.returnType == returnType && it.parameterTypes.map(CharSequence::toString) == parameters
        }
        // At each branch's own label, so nothing reaches a branch without the extension's answer. The
        // last first, so the indexes of the ones before it stay put.
        for (branch in branches.sortedByDescending { it.at }) {
            method.addInstructionsAtControlFlowLabel(
                branch.at,
                """
                    invoke-static { v${branch.register} }, $PRODUCT_TAG_INDICATOR
                    move-result v${branch.register}
                """,
            )
        }
    }
}

/**
 * Finds where Instagram picks the products indicator for a post. The indicator enum is the one
 * enum naming both [PRODUCTS] and [SHOPPING_ADS], its products constant is the field its static
 * initializer writes right after loading that name, and every method handing that constant back is
 * an instance method answering the enum, which reads it straight after a static check's yes, once.
 * On 450's 385611438 that's LX/04pB->A06 answering LX/04rH.A0I after LX/04rE->A00. 456 adds a second
 * picker for its newer feed model, taking that model's parts in place of a post (`LX/00gI;->A0A`
 * beside `A09` on 386214574), with the same static check, so both are hooked. 458 keeps only the
 * newer model's picker (`LX/03p7;->A0F` on 386421780), whose Redex moved the answer to the method's
 * end, where the static check's yes and a second check of the post's tagged items both jump to it
 * ([productTagSite]). Anything else is an update this patch hasn't seen, and it stops.
 */
internal fun BytecodePatchContext.findProductTagIndicators(): List<ProductTagIndicator> {
    val enums = classesHolding(PRODUCTS, SHOPPING_ADS).filter { it.superclass == "Ljava/lang/Enum;" }
    val enum = enums.singleOrNull() ?: refuse("expected one enum naming $PRODUCTS and $SHOPPING_ADS, found ${enums.map { it.type }}")
    val clinit = enum.methods.singleOrNull { it.name == "<clinit>" } ?: refuse("${enum.type} has no static initializer")
    val init = clinit.implementation?.instructions?.toList().orEmpty()
    val named = init.indices.filter { stringLoadedAt(init, it) == PRODUCTS }
    val nameAt = named.singleOrNull() ?: refuse("${enum.type} loads $PRODUCTS ${named.size} times, expected once")
    val writeAt = (nameAt + 1 until init.size).firstOrNull { at ->
        init[at].opcode == Opcode.SPUT_OBJECT && init[at].field()?.let { it.definingClass == enum.type && it.type == enum.type } == true
    } ?: refuse("${enum.type} never keeps its $PRODUCTS constant")
    if ((nameAt + 1 until writeAt).any { stringLoadedAt(init, it) != null }) {
        refuse("${enum.type} loads another name before it keeps its $PRODUCTS constant")
    }
    val products = init[writeAt].field()!!

    val sites = classesAccessing(enum.type, products.name, Opcode.SGET_OBJECT).flatMap { classDef ->
        classDef.methods.flatMap { method ->
            val code = method.implementation?.instructions?.toList().orEmpty()
            code.indices.filter { code.returnsConstant(it, products) }.map { method to it }
        }
    }
    if (sites.isEmpty()) refuse("expected a method answering ${enum.type}.${products.name} ($PRODUCTS), found none")
    val twice = sites.groupBy { (method, _) -> method }.filterValues { it.size > 1 }.keys
    if (twice.isNotEmpty()) refuse("${twice.joinToString { "${it.definingClass}->${it.name}" }} answers $PRODUCTS more than once")
    return sites.map { (method, readAt) -> productTagSite(method, readAt, enum.type) }
}

/**
 * Checks one method answering the products constant at [readAt] and says where its checks' answers
 * go. Every way into the answer is a branch on a check's yes: up to 457 the answer follows the
 * `if-eqz` on a static check, a no jumping on to the next indicator; 458's Redex keeps the answer at
 * the method's end, after a return, and each check's `if-nez` jumps to it, a no going on below the
 * branch. A branch there takes the `move-result` of a boolean call before it (right before it up to
 * 458, a few instructions up on 459), and at least one of them a static check's. Nothing else may
 * reach the answer.
 */
private fun productTagSite(method: Method, readAt: Int, enumType: String): ProductTagIndicator {
    val where = "${method.definingClass}->${method.name}"
    if (AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != enumType) {
        refuse("$where isn't an instance method answering $enumType")
    }

    val code = method.implementation!!.instructions.toList()
    val addresses = code.runningFold(0) { at, instruction -> at + instruction.codeUnits }
    val answerAddress = addresses[readAt]
    fun target(at: Int) = addresses[at] + (code[at] as OffsetInstruction).codeOffset
    val targets = jumpTargets(method, code, addresses)
    // Where the boolean call is whose answer the branch at [branchAt] tests: right before it up to 458,
    // or further up with other work between that leaves the answer alone and that nothing jumps into
    // (459's LX/06mS->A0G reads a lazy value between its static check and the branch on 386513489).
    fun checkAt(branchAt: Int): Int? {
        val register = (code[branchAt] as OneRegisterInstruction).registerA
        val answerAt = (branchAt - 1 downTo 0).firstOrNull { at ->
            val written = code[at]
            written.opcode.setsRegister() && written is OneRegisterInstruction &&
                (written.registerA == register || (written.opcode.setsWideRegister() && written.registerA + 1 == register))
        } ?: return null
        val answer = code[answerAt]
        if (answer.opcode != Opcode.MOVE_RESULT || (answer as OneRegisterInstruction).registerA != register) return null
        // A jump onto the branch itself is refused by name below.
        if ((answerAt + 1 until branchAt).any { addresses[it] in targets }) return null
        val called = (code.getOrNull(answerAt - 1) as? ReferenceInstruction)?.reference as? MethodReference
        return (answerAt - 1).takeIf { called?.returnType == "Z" }
    }
    fun calledBefore(branchAt: Int): MethodReference? =
        checkAt(branchAt)?.let { (code[it] as ReferenceInstruction).reference as MethodReference }
    fun isStaticCheck(branchAt: Int) = checkAt(branchAt)?.let { code[it].opcode == Opcode.INVOKE_STATIC } == true

    val branches = mutableListOf<Int>()
    val before = code.getOrNull(readAt - 1)
    if (before != null && before.opcode.canContinue()) {
        // The answer follows the branch: a yes falls through to it.
        if (before.opcode != Opcode.IF_EQZ || !isStaticCheck(readAt - 1)) {
            refuse("$where doesn't read $PRODUCTS straight after a static check's yes")
        }
        // A no goes on to the next indicator: right after the return on 450, or a block Redex moved
        // elsewhere on 456 (LX/00gI;->A09 jumps from 173 to 221 on 386214574). It may not land on the
        // products answer itself.
        val noTarget = target(readAt - 1)
        if (noTarget == answerAddress || noTarget == addresses[readAt + 1] || noTarget !in addresses) {
            refuse("$where doesn't go on to its next indicator after a no")
        }
        branches += readAt - 1
    }
    code.forEachIndexed { at, instruction ->
        if (instruction !is OffsetInstruction || instruction.opcode == Opcode.FILL_ARRAY_DATA) return@forEachIndexed
        if (instruction.opcode == Opcode.PACKED_SWITCH || instruction.opcode == Opcode.SPARSE_SWITCH) {
            val payload = code.getOrNull(addresses.indexOf(target(at))) as? SwitchPayload
            if (payload?.switchElements?.any { addresses[at] + it.offset == answerAddress } == true) {
                refuse("$where switches onto its $PRODUCTS answer")
            }
            return@forEachIndexed
        }
        if (target(at) != answerAddress) return@forEachIndexed
        // A yes jumps to the answer, and a no goes on below the branch, which isn't the answer.
        if (instruction.opcode != Opcode.IF_NEZ || calledBefore(at) == null || at + 1 == readAt) {
            refuse("$where jumps to $PRODUCTS other than on a check's yes")
        }
        branches += at
    }
    if (method.implementation?.tryBlocks?.any { block -> block.exceptionHandlers.any { it.handlerCodeAddress == answerAddress } } == true) {
        refuse("$where handles an exception with its $PRODUCTS answer")
    }
    if (branches.none(::isStaticCheck)) refuse("$where doesn't read $PRODUCTS straight after a static check's yes")

    // The hook turns the register into an int it passes on, so nothing but the check's answer may reach
    // a branch: another jump, switch or handler landing on it could bring a reference in its place.
    return ProductTagIndicator(
        method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        branches.sorted().map { branchAt ->
            val register = (code[branchAt] as OneRegisterInstruction).registerA
            if (register > 15) refuse("$where keeps its check's answer in v$register, past v15")
            if (addresses[branchAt] in targets) refuse("$where has another way into the branch on its check besides the check")
            ProductTagBranch(branchAt, register)
        },
    )
}

/**
 * The code addresses [code] of [method] can jump or be thrown to: the targets of its gotos and
 * conditional branches, of its switches through their payloads (offsets relative to the switch), and
 * its exception handlers.
 */
private fun jumpTargets(method: Method, code: List<Instruction>, addresses: List<Int>): Set<Int> {
    val targets = HashSet<Int>()
    code.forEachIndexed { at, instruction ->
        when (instruction.opcode) {
            Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH -> {
                val payloadAt = addresses.indexOf(addresses[at] + (instruction as OffsetInstruction).codeOffset)
                val payload = code.getOrNull(payloadAt) as? SwitchPayload
                payload?.switchElements?.forEach { targets += addresses[at] + it.offset }
            }
            Opcode.FILL_ARRAY_DATA -> Unit
            else -> if (instruction is OffsetInstruction) targets += addresses[at] + instruction.codeOffset
        }
    }
    method.implementation?.tryBlocks?.forEach { block ->
        block.exceptionHandlers.forEach { targets += it.handlerCodeAddress }
    }
    return targets
}

/** Whether the instruction at [at] reads [constant] and the next one returns it. */
private fun List<Instruction>.returnsConstant(at: Int, constant: FieldReference): Boolean {
    val read = this[at]
    if (read.opcode != Opcode.SGET_OBJECT || read.field()?.toString() != constant.toString()) return false
    val back = getOrNull(at + 1) ?: return false
    return back.opcode == Opcode.RETURN_OBJECT &&
        (back as OneRegisterInstruction).registerA == (read as OneRegisterInstruction).registerA
}

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: the products indicator: $detail")
