/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.comment.arguments
import app.morphe.patches.instagram.misc.comment.call
import app.morphe.patches.instagram.misc.comment.code
import app.morphe.patches.instagram.misc.comment.discovering
import app.morphe.patches.instagram.misc.comment.parameters
import app.morphe.patches.instagram.misc.comment.reference
import app.morphe.patches.instagram.misc.comment.refuse
import app.morphe.patches.instagram.misc.comment.writes
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val LIKES_PATCH = "Hide comments"

/** The SettingsStatus flag the likes part turns on when it goes in. */
internal const val COMMENT_LIKES_STATUS = "commentLikes"

/** Asked right before a comment row adds its heart and like count: true skips the add. */
internal const val COMMENT_LIKES_HIDDEN = "$EXTENSION_PACKAGE/feed/CommentLikes;->hidden()Z"

/** The test tag on the heart beside a comment. */
internal const val COMMENT_LIKE_TAG = "row_comment_like_button"

/** The test tag on the like count under that heart, loaded by the same component's code. */
internal const val COMMENT_LIKE_COUNT_TAG = "row_comment_textview_like_count"

private fun MethodReference.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Method.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private val ADDS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE)

/**
 * The method that builds a comment row's right-hand column, and the one add in it that puts the
 * heart and like count into that column, with a register a check in front of the add may borrow.
 * The check goes in at [hookAt], the add itself or, where other code jumps onto the add too, the
 * field store right before it. On the lambda route ([lambdaLikesPlans]) the "add" is the static helper call that adds
 * the lambda's heart. Plain text and numbers only, like [CommentRowReplyPlan].
 */
internal class CommentRowLikesPlan(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val component: String,
    val hookAt: Int,
    val addAt: Int,
    val add: String,
    val free: Int,
)

/** The stores a check in front of a shared add may skip along with it. */
private val FIELD_STORES = setOf(
    Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
    Opcode.SPUT, Opcode.SPUT_WIDE, Opcode.SPUT_OBJECT, Opcode.SPUT_BOOLEAN, Opcode.SPUT_BYTE, Opcode.SPUT_CHAR, Opcode.SPUT_SHORT,
)

/**
 * Where [method] adds a new [component] to a list, or null when it doesn't: one new-instance of it,
 * then straight code that fills its fields without writing its register again or branching, up to
 * a collection add that takes it as its one argument and whose answer nothing reads. Answers where
 * a check goes and where the add is. That's the add itself unless other code jumps onto it: every
 * 460 build's Redex ends the heart's code and other code in one shared add (`LX/0YHU;->A0p` on
 * 386614099 makes the heart at 540 and adds it at 554, where a branch from elsewhere lands too;
 * `LX/0Z14;->A0p` on 386614098, `LX/0Rca;->A0p` on 386614100, `LX/0ZuY;->A0p` on 386614101), and there the
 * check goes on the heart's own path, in front of the store right before the add, a field of the
 * heart or Redex's store fence. Skipping that store with the add leaves nothing else changed.
 */
private fun likesAddAt(method: Method, component: String): Pair<Int, Int>? {
    val code = method.code()
    val made = code.indices.filter { code[it].opcode == Opcode.NEW_INSTANCE && code[it].reference()?.toString() == component }
    val at = made.singleOrNull() ?: return null
    val register = (code[at] as OneRegisterInstruction).registerA
    val targets = method.jumpTargets()
    for (index in at + 1 until code.size) {
        val instruction = code[index]
        if (instruction is OffsetInstruction || instruction.writes(register)) return null
        val call = instruction.call()
        val arguments = if (call == null) emptyList() else instruction.arguments()
        if (call == null || register !in arguments || call.name == "<init>" && arguments.first() == register) {
            if (index in targets) return null
            continue
        }
        val add = instruction.opcode in ADDS && call.name == "add" && call.returnType == "Z" &&
            call.parameters() == listOf("Ljava/lang/Object;") && arguments.getOrNull(1) == register
        val unread = code.getOrNull(index + 1)?.opcode != Opcode.MOVE_RESULT
        if (!add || !unread || index + 1 >= code.size) return null
        if (index !in targets) return index to index
        val store = index - 1
        if (store <= at || code[store].opcode !in FIELD_STORES) return null
        val field = code[store].reference() as? FieldReference ?: return null
        val skippable = if (code[store].opcode in SPUTS) field.definingClass.startsWith(REDEX_FENCE) else
            (code[store] as TwoRegisterInstruction).registerB == register
        return if (skippable) store to index else null
    }
    return null
}

private val SPUTS = setOf(Opcode.SPUT, Opcode.SPUT_WIDE, Opcode.SPUT_OBJECT, Opcode.SPUT_BOOLEAN, Opcode.SPUT_BYTE, Opcode.SPUT_CHAR, Opcode.SPUT_SHORT)

/** The class Redex's store fences write a static of after filling a new object. */
private const val REDEX_FENCE = "Lredex/"

/**
 * Finds every place a comment row puts a heart and like count into its column. Instagram draws them
 * with two components, each a class with a method loading both [COMMENT_LIKE_TAG] and
 * [COMMENT_LIKE_COUNT_TAG]: one the row's own text column adds under its Reply line, and one the
 * row's container, and a second row, add on the right. Every method making one of them has to add
 * it the one way [likesAddAt] reads, or be a lambda body whose answer the column adds through a
 * helper ([lambdaLikesPlans]), so the switch takes every heart off or goes in for none. Every
 * refusal happens here, before anything changes.
 */
internal fun findCommentRowLikes(): List<CommentRowLikesPlan> = discovering(LIKES_PATCH) {
    // A static pool of shared strings answers both too, and it answers them as strings.
    val components = classesLoadingString(COMMENT_LIKE_TAG)
        .filter { type ->
            type.methods.any {
                it.returnType != "Ljava/lang/String;" && loadsString(it, COMMENT_LIKE_TAG) && loadsString(it, COMMENT_LIKE_COUNT_TAG)
            }
        }
        .map { it.type }.distinct()
    if (components.isEmpty()) refuse("expected a component loading both \"$COMMENT_LIKE_TAG\" and \"$COMMENT_LIKE_COUNT_TAG\", found 0")
    components.flatMap { component ->
        val makers = classesCreating(component).flatMap { it.methods }.filter { method ->
            method.code().any { it.opcode == Opcode.NEW_INSTANCE && it.reference()?.toString() == component }
        }
        if (makers.isEmpty()) refuse("nothing makes $component, the heart loading \"$COMMENT_LIKE_TAG\": found 0")
        makers.flatMap { row ->
            val (hookAt, addAt) = likesAddAt(row, component) ?: return@flatMap (
                lambdaLikesPlans(row, component)
                    ?: refuse("${row.text()} makes $component, the heart loading \"$COMMENT_LIKE_TAG\", without one plain add to its column")
                )
            val code = row.code()
            val free = row.freeLocalsAt("$LIKES_PATCH: like add in ${row.text()}", hookAt, 1, listOf(addAt + 1), 255, code[addAt].arguments()).single()
            listOf(
                CommentRowLikesPlan(
                    row.definingClass, row.name, row.parameterTypes.map(Any::toString), row.returnType,
                    component, hookAt, addAt, code[addAt].call()!!.text(), free,
                ),
            )
        }
    }.distinctBy { listOf(it.type, it.name, it.parameters, it.hookAt) }
}

private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val FUNCTION1_INVOKE = "$FUNCTION1->invoke(Ljava/lang/Object;)Ljava/lang/Object;"

/**
 * Every 460 build makes a heart in a merged Kotlin lambda (Redex): one class whose `invoke` picks
 * the body by an int it was made with. The body [row] either is a static method of that class an arm
 * of the switch calls (`LX/0QF1;->A0B` on 386614099, `LX/0C24;->A0C` on 386614100, `LX/0Q22;->A0B`
 * on 386614101; `LX/0C58;->A0Z` on 386513489, case 0xf) or is the arm itself (`LX/0RES;->invoke` on
 * 386614098; `LX/0H88;->invoke` on 386513438, case 1), and returns the new [component] straight.
 * The names below were read off 386513489 and 386513438. The component holding the comment's
 * right column makes that lambda with the heart's case and stores it in a Function1 field
 * (`LX/0YEt;->A02`), and the column reads the field and hands it to a static helper that invokes it
 * and adds a non-null answer to the column (`LX/0C33;->A1V`). The check goes in front of that
 * helper call, so a yes leaves the heart out. A column may also invoke the lambda and add its answer
 * itself ([inlinedLambdaAdd], `LX/0dst;->A0o` on 386513438); then the check goes in front of the
 * field read and a yes lands past the add. Null when [row] isn't such a body; refuses when the
 * lambda is made or read some other way, or the field holds anything else.
 */
private fun lambdaLikesPlans(row: Method, component: String): List<CommentRowLikesPlan>? {
    val lambda = row.definingClass
    val invoke = classDefByOrNull(lambda)?.methods?.singleOrNull {
        it.name == "invoke" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
            it.returnType == "Ljava/lang/Object;" && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: return null
    val code = invoke.code()
    val arms = switchArms(code) ?: return null
    val keys = if (invoke.text() == row.text()) {
        val made = code.indices.singleOrNull { code[it].opcode == Opcode.NEW_INSTANCE && code[it].reference()?.toString() == component } ?: return null
        if (!returnsMadeStraight(code, made)) return null
        val start = arms.values.filter { it <= made }.maxOrNull() ?: return null
        if ((start until made).any { code[it] is OffsetInstruction || code[it].opcode in ENDS }) return null
        arms.filterValues { it == start }.keys
    } else {
        if (!AccessFlags.STATIC.isSet(row.accessFlags)) return null
        val body = row.code()
        val made = body.indices.singleOrNull { body[it].opcode == Opcode.NEW_INSTANCE && body[it].reference()?.toString() == component } ?: return null
        if (!returnsMadeStraight(body, made)) return null
        arms.filterValues { start ->
            val answer = (code.getOrNull(start + 1) as? OneRegisterInstruction)?.registerA
            code[start].call()?.text() == row.text() && code[start].opcode == Opcode.INVOKE_STATIC &&
                code.getOrNull(start + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT &&
                code.getOrNull(start + 2)?.opcode == Opcode.RETURN_OBJECT && (code[start + 2] as OneRegisterInstruction).registerA == answer
        }.keys
    }
    if (keys.isEmpty()) return null
    val where = "${row.text()}, the body of the heart loading \"$COMMENT_LIKE_TAG\","
    // Every lambda made with the heart's case goes straight into one Function1 field. The class
    // serves many other lambdas across the app, so a making whose case can't be read is another's.
    val stores = mutableSetOf<Pair<String, Int>>()
    val fields = classesCreating(lambda).flatMap { it.methods }.flatMap { maker ->
        val made = maker.code()
        made.indices.filter { made[it].opcode == Opcode.NEW_INSTANCE && made[it].reference()?.toString() == lambda }.mapNotNull { at ->
            val register = (made[at] as OneRegisterInstruction).registerA
            val init = (at + 1 until minOf(made.size, at + 12)).firstOrNull { index ->
                made[index].call()?.let { it.name == "<init>" && it.definingClass == lambda } == true && made[index].arguments().firstOrNull() == register
            } ?: return@mapNotNull null
            if (made[init].call()!!.parameters().lastOrNull() != "I") return@mapNotNull null
            val case = made[init].arguments().last()
            val key = constantBefore(made, init, case)
            if (key == null || key !in keys) return@mapNotNull null
            val handed = mutableListOf<Int>()
            for (index in init + 1 until minOf(made.size, init + 12)) {
                val step = made[index]
                if (register in step.arguments() || step.opcode == Opcode.IPUT_OBJECT && (step as TwoRegisterInstruction).registerA == register ||
                    step.opcode in OBJECT_MOVES && (step as TwoRegisterInstruction).registerB == register
                ) {
                    handed += index
                }
                if (step.writes(register)) break
            }
            val store = handed.singleOrNull()?.takeIf { made[it].opcode == Opcode.IPUT_OBJECT }
                ?: refuse("$where is made in ${maker.text()} and not kept in one field")
            val field = made[store].reference() as? FieldReference
            if (field == null || field.type != FUNCTION1) refuse("$where is made in ${maker.text()} and not kept in one Function1 field")
            stores += maker.text() to store
            field
        }
    }.distinctBy { "$it" }
    if (fields.isEmpty()) refuse("$where is made nowhere with its case: found 0")
    return fields.flatMap { field ->
        classesAccessing(field.definingClass, field.name, Opcode.IPUT_OBJECT).flatMap { it.methods }.forEach { writer ->
            val written = writer.code()
            written.indices.filter { written[it].opcode == Opcode.IPUT_OBJECT && "${written[it].reference()}" == "$field" }.forEach { at ->
                if ((writer.text() to at) !in stores) refuse("${writer.text()} keeps something else in $field, the field of the heart loading \"$COMMENT_LIKE_TAG\"")
            }
        }
        val readers = classesAccessing(field.definingClass, field.name, Opcode.IGET_OBJECT).flatMap { it.methods }.filter { reader ->
            reader.code().any { it.opcode == Opcode.IGET_OBJECT && "${it.reference()}" == "$field" }
        }
        if (readers.isEmpty()) refuse("nothing reads $field, the heart's lambda field: found 0")
        readers.flatMap { reader ->
            val read = reader.code()
            read.indices.filter { read[it].opcode == Opcode.IGET_OBJECT && "${read[it].reference()}" == "$field" }.map { at ->
                val function = (read[at] as TwoRegisterInstruction).registerA
                inlinedLambdaAdd(reader, at, function)?.let { addAt ->
                    if (reader.jumpTargets().any { it in at..addAt }) refuse("${reader.text()} jumps into its heart lambda's add")
                    val free = reader.freeLocalsAt("$LIKES_PATCH: like add in ${reader.text()}", at, 1, listOf(addAt + 1), 255, read[addAt].arguments() + function).single()
                    return@map CommentRowLikesPlan(
                        reader.definingClass, reader.name, reader.parameterTypes.map(Any::toString), reader.returnType,
                        component, at, addAt, read[addAt].call()!!.text(), free,
                    )
                }
                val call = (at + 1 until minOf(read.size, at + 4)).firstOrNull { index ->
                    read[index].opcode == Opcode.INVOKE_STATIC || read[index].opcode == Opcode.INVOKE_STATIC_RANGE
                }?.takeIf { index -> (at + 1 until index).none { read[it].writes(function) } && function in read[index].arguments() }
                    ?: refuse("${reader.text()} reads $field, the heart's lambda, without handing it to a helper or adding its answer itself")
                val helper = read[call].call()!!
                if (!addsWhatItAnswers(helper, read[call].arguments(), function)) {
                    refuse("${reader.text()} hands the heart's lambda to ${helper.text()}, not a plain add of its answer")
                }
                if (call in reader.jumpTargets()) refuse("${reader.text()} jumps onto its heart lambda's add")
                val free = reader.freeLocalsAt("$LIKES_PATCH: like add in ${reader.text()}", call, 1, listOf(call + 1), 255, read[call].arguments()).single()
                CommentRowLikesPlan(
                    reader.definingClass, reader.name, reader.parameterTypes.map(Any::toString), reader.returnType,
                    component, call, call, helper.text(), free,
                )
            }
        }
    }
}

/**
 * Where [reader] adds the answer of the heart's lambda it read at [at] into register [function] with
 * no helper between: the read, `invoke-interface` of the lambda on one argument, `move-result-object`,
 * `if-eqz` on the answer landing right after the add, and the add of the answer to a collection,
 * whose own answer is dropped. The add's index, or null when the read is followed by anything else.
 * Refuses when the skipped read or answer is still read after the add, which a yes would leave unset.
 */
private fun inlinedLambdaAdd(reader: Method, at: Int, function: Int): Int? {
    val code = reader.code()
    if (at + 5 >= code.size) return null
    val (invoked, result, branch, add) = code.subList(at + 1, at + 5)
    val answer = (result as? OneRegisterInstruction)?.registerA ?: return null
    val added = add.call() ?: return null
    val shape = invoked.opcode == Opcode.INVOKE_INTERFACE && invoked.call()?.text() == FUNCTION1_INVOKE &&
        invoked.arguments().firstOrNull() == function && invoked.arguments().size == 2 &&
        result.opcode == Opcode.MOVE_RESULT_OBJECT &&
        branch.opcode == Opcode.IF_EQZ && (branch as OneRegisterInstruction).registerA == answer &&
        add.opcode in ADDS && added.name == "add" && added.returnType == "Z" && added.parameters() == listOf("Ljava/lang/Object;") &&
        add.arguments().getOrNull(1) == answer && code[at + 5].opcode !in ADD_RESULTS
    if (!shape) return null
    val flow = ControlFlow.of(reader)
    if (flow.normal[at + 3].toSet() != setOf(at + 4, at + 5)) return null
    val after = RegisterLiveness.of(reader).liveInto(at + 5)
    val unset = setOf(function, answer).filter { it in after }.sorted()
    if (unset.isNotEmpty()) refuse("${reader.text()} reads ${unset.joinToString { "v$it" }} after adding the heart lambda's answer, which skipping the add leaves unset")
    return at + 4
}

private val ADD_RESULTS = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)

private val OBJECT_MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

/** The instructions an arm ends with before falling into the next. */
private val ENDS = setOf(Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID, Opcode.RETURN_WIDE, Opcode.THROW)

/**
 * Whether the object made at [made] is constructed and then returned with nothing between but the
 * moves lining up a range constructor's arguments (460's `LX/0RES;->invoke` on 386614098).
 */
private fun returnsMadeStraight(code: List<Instruction>, made: Int): Boolean {
    val register = (code[made] as OneRegisterInstruction).registerA
    val at = (made + 1 until code.size).firstOrNull { code[it].opcode !in MOVES || code[it].writes(register) } ?: return false
    val init = code[at].takeIf { it.call()?.name == "<init>" && it.arguments().firstOrNull() == register } ?: return false
    val back = code.getOrNull(at + 1)
    return init.opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE) &&
        back?.opcode == Opcode.RETURN_OBJECT && (back as OneRegisterInstruction).registerA == register
}

/** The one switch in [code]: each key and the index its arm starts at, or null without exactly one. */
private fun switchArms(code: List<Instruction>): Map<Int, Int>? {
    val switches = code.indices.filter { code[it].opcode == Opcode.PACKED_SWITCH || code[it].opcode == Opcode.SPARSE_SWITCH }
    val at = switches.singleOrNull() ?: return null
    val offsets = IntArray(code.size + 1).also { for (index in code.indices) it[index + 1] = it[index] + code[index].codeUnits }
    val byOffset = (0 until code.size).associateBy { offsets[it] }
    val payload = byOffset[offsets[at] + (code[at] as OffsetInstruction).codeOffset]?.let { code[it] } as? SwitchPayload ?: return null
    return payload.switchElements.mapNotNull { element -> byOffset[offsets[at] + element.offset]?.let { element.key to it } }.toMap()
}

private val MOVES = OBJECT_MOVES + setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16,
)

/** The constant [register] holds at [at], read back through plain moves in the order the code is in, or null. */
private tailrec fun constantBefore(code: List<Instruction>, at: Int, register: Int): Int? {
    val writer = (at - 1 downTo 0).firstOrNull { code[it].writes(register) } ?: return null
    if (code[writer].opcode !in MOVES) return constantIn(code[writer])
    return constantBefore(code, writer, (code[writer] as TwoRegisterInstruction).registerB)
}

/** The literal a narrow constant writes, or null. */
private fun constantIn(instruction: Instruction): Int? =
    if (instruction.opcode in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)) (instruction as NarrowLiteralInstruction).narrowLiteral else null

/**
 * Whether [helper], handed [arguments] with the lambda in [function], only invokes that lambda on
 * one argument and adds a non-null answer to a collection: `invoke-interface`, `move-result-object`,
 * `if-eqz` on it past the add, the add, `return-void`.
 */
private fun addsWhatItAnswers(helper: MethodReference, arguments: List<Int>, function: Int): Boolean {
    if (helper.returnType != "V") return false
    val method = classDefByOrNull(helper.definingClass)?.methods?.singleOrNull {
        it.name == helper.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == helper.parameters()
    } ?: return false
    val implementation = method.implementation ?: return false
    val code = method.code().filter { it.opcode != Opcode.NOP }
    if (code.size != 5) return false
    val parameter = implementation.registerCount - arguments.size + arguments.indexOf(function)
    val (invoked, result, branch, add, done) = code
    val answer = (result as? OneRegisterInstruction)?.registerA
    val added = add.call()
    return invoked.opcode == Opcode.INVOKE_INTERFACE && invoked.call()?.text() == FUNCTION1_INVOKE &&
        invoked.arguments().firstOrNull() == parameter &&
        result.opcode == Opcode.MOVE_RESULT_OBJECT &&
        branch.opcode == Opcode.IF_EQZ && (branch as OneRegisterInstruction).registerA == answer &&
        add.opcode in ADDS && added?.name == "add" && added.returnType == "Z" && added.parameters() == listOf("Ljava/lang/Object;") &&
        add.arguments().getOrNull(1) == answer &&
        done.opcode == Opcode.RETURN_VOID
}

/** [findCommentRowLikes], or null with a note, so Hide comments goes in leaving the hearts on comments alone. */
internal fun findCommentRowLikesOrWarn(): List<CommentRowLikesPlan>? = try {
    findCommentRowLikes()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $LIKES_PATCH goes in leaving the heart and like count on comments alone.")
    null
}

/**
 * Hooks every add [findCommentRowLikes] planned, the last one in a method first, so a hook going in
 * never moves an add still waiting for its own.
 */
internal fun hideCommentRowLikes(plans: List<CommentRowLikesPlan>) =
    plans.sortedByDescending { it.addAt }.forEach { hideCommentRowLikes(it) }

/**
 * Puts a [COMMENT_LIKES_HIDDEN] check in front of the add, or of the store right before a shared
 * add: on a yes the column goes on without the heart and its count, and the row is built as before.
 * Nothing jumps onto where the check goes (the find makes sure), so it goes in on its own.
 */
internal fun hideCommentRowLikes(plan: CommentRowLikesPlan) = discovering(LIKES_PATCH) {
    val method = mutableClassDefBy(plan.type).methods.single {
        it.name == plan.name && it.returnType == plan.returnType && it.parameterTypes.map(Any::toString) == plan.parameters
    }
    if (method.getInstruction(plan.addAt).call()?.text() != plan.add) refuse("${method.text()} changed before the like add could be hooked")
    method.addInstructions(
        plan.hookAt,
        """
            invoke-static { }, $COMMENT_LIKES_HIDDEN
            move-result v${plan.free}
            if-nez v${plan.free}, :skip
        """,
        ExternalLabel("skip", method.getInstruction(plan.addAt + 1)),
    )
}

/** The test tag on the dislike button a Compose comment row draws under the heart's count. */
internal const val COMMENT_DISLIKE_TAG = "row_comment_dislike_button_right_aligned"

/** The constants a composable loads its group's key with. */
private val GROUP_KEYS = setOf(Opcode.CONST, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST_HIGH16)

/**
 * The composable a Compose comment row draws its right column with, and the local its first
 * instruction loads the group's key into, free before that. Plain text and numbers only.
 */
internal class ComposedRowLikesPlan(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val free: Int,
)

/**
 * Instagram can draw a comment row with Compose instead of components (#850). There the heart, its count
 * and the dislike button under them are one static composable, the one method loading both
 * [COMMENT_LIKE_COUNT_TAG] and [COMMENT_DISLIKE_TAG], so the switch leaves the whole call out: a
 * composable that opens no group of its own keeps every group and slot Compose remembered for the
 * row whole, where skipping a part of one wouldn't. It has to open its group first thing, a const
 * of the key into a local and then its first parameter, the composer, taking that key, with nothing
 * jumping back to its start.
 */
internal fun findComposedRowLikes(): ComposedRowLikesPlan = discovering(LIKES_PATCH) {
    val columns = classesLoadingString(COMMENT_DISLIKE_TAG).flatMap { it.methods }.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            loadsString(it, COMMENT_LIKE_COUNT_TAG) && loadsString(it, COMMENT_DISLIKE_TAG)
    }
    val column = columns.singleOrNull()
        ?: refuse("expected one composable loading both \"$COMMENT_LIKE_COUNT_TAG\" and \"$COMMENT_DISLIKE_TAG\", found ${columns.size}")
    val code = column.code()
    val parameterRegisters = column.parameterTypes.map { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }.sum()
    val locals = column.implementation!!.registerCount - parameterRegisters
    val key = code.first()
    val free = (key as? OneRegisterInstruction)?.registerA?.takeIf { key.opcode in GROUP_KEYS && it < locals }
    val opens = code.firstOrNull { it.call() != null }
    val composer = column.parameterTypes.firstOrNull()?.toString()
    if (free == null || opens?.opcode != Opcode.INVOKE_INTERFACE || opens.call()!!.definingClass != composer ||
        opens.call()!!.parameters() != listOf("I") || opens.arguments().getOrNull(1) != free
    ) refuse("${column.text()} doesn't open its group first thing")
    if (0 in column.jumpTargets()) refuse("${column.text()} jumps back to its start")
    ComposedRowLikesPlan(column.definingClass, column.name, column.parameterTypes.map(Any::toString), free)
}

/** [findComposedRowLikes], or null with a note, so Hide comments goes in leaving a Compose row's heart alone. */
internal fun findComposedRowLikesOrWarn(): ComposedRowLikesPlan? = try {
    findComposedRowLikes()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $LIKES_PATCH goes in leaving the heart and like count on a Compose comment row alone.")
    null
}

/**
 * Puts a [COMMENT_LIKES_HIDDEN] check first in the composable: on a yes it returns before opening
 * its group, so the row is drawn without the column. The key's local is written right after, so
 * the check may use it.
 */
internal fun hideComposedRowLikes(plan: ComposedRowLikesPlan) = discovering(LIKES_PATCH) {
    val method = mutableClassDefBy(plan.type).methods.single {
        it.name == plan.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == plan.parameters
    }
    if ((method.getInstruction(0) as? OneRegisterInstruction)?.registerA != plan.free) refuse("${method.text()} changed before its heart could be hooked")
    method.addInstructions(
        0,
        """
            invoke-static { }, $COMMENT_LIKES_HIDDEN
            move-result v${plan.free}
            if-eqz v${plan.free}, :draw
            return-void
        """,
        ExternalLabel("draw", method.getInstruction(0)),
    )
}

/** The test tag on the message button a Compose comment's action row draws before its heart. */
internal const val COMMENT_MESSAGE_TAG = "row_comment_message_button"

private val COPIES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)

/**
 * The composable drawing a Compose comment's action row, and where it branches on its flag for the
 * heart. Plain text and numbers only.
 *
 * @param branchAt the `if-eqz` on the flag, whose target [skipTo] is where a false flag goes
 * @param free a local the check in front of the branch may borrow
 */
internal class ComposedActionRowLikesPlan(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val branchAt: Int,
    val skipTo: Int,
    val free: Int,
)

/** The instruction the branch at [at] of [code] lands on. */
private fun heartBranchTarget(code: List<Instruction>, at: Int): Int {
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    return address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)
}

/**
 * The Compose sheet can draw a row of buttons under each comment (#850), a message button and then
 * the heart, inline in one static composable, the one method loading both [COMMENT_MESSAGE_TAG] and
 * [COMMENT_LIKE_TAG]. No group of its own holds the heart, so there's no call to leave out. The
 * composable is handed booleans for its parts, though, each copied into a local, and the heart's is
 * tested once, after the message button: a false flag skips the heart to where the row's groups
 * close, a path Instagram's own code takes for a row without a heart. That branch is the one
 * `if-eqz` on a local copied from a boolean parameter with the message tag before it and the like
 * tag between it and its target, and nothing may jump onto it.
 */
internal fun findComposedActionRowLikes(): ComposedActionRowLikesPlan = discovering(LIKES_PATCH) {
    val rows = classesLoadingString(COMMENT_MESSAGE_TAG).flatMap { it.methods }.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            loadsString(it, COMMENT_MESSAGE_TAG) && loadsString(it, COMMENT_LIKE_TAG)
    }
    val row = rows.singleOrNull()
        ?: refuse("expected one composable loading both \"$COMMENT_MESSAGE_TAG\" and \"$COMMENT_LIKE_TAG\", found ${rows.size}")
    val code = row.code()
    val flags = mutableSetOf<Int>()
    var register = row.localRegisterCount()
    for (type in row.parameterTypes) {
        if (type.toString() == "Z") flags += register
        register += if (type.toString() == "J" || type.toString() == "D") 2 else 1
    }
    val messages = code.indices.filter { stringLoadedAt(code, it) == COMMENT_MESSAGE_TAG }
    val likes = code.indices.filter { stringLoadedAt(code, it) == COMMENT_LIKE_TAG }
    val branches = code.indices.filter { at ->
        if (code[at].opcode != Opcode.IF_EQZ) return@filter false
        val flag = (code[at] as OneRegisterInstruction).registerA
        val copied = (0 until at).any { from ->
            code[from].opcode in COPIES && (code[from] as TwoRegisterInstruction).let { it.registerA == flag && it.registerB in flags }
        }
        val target = heartBranchTarget(code, at)
        copied && messages.any { it < at } && likes.any { it in at + 1 until target }
    }
    val branchAt = branches.singleOrNull()
        ?: refuse("expected one branch on a boolean in ${row.text()} skipping \"$COMMENT_LIKE_TAG\", found ${branches.size}")
    if (branchAt in row.jumpTargets()) refuse("${row.text()} jumps onto its branch on the heart")
    val skipTo = heartBranchTarget(code, branchAt)
    val free = row.freeLocalsAt("$LIKES_PATCH: the action row's heart in ${row.text()}", branchAt, 1, listOf(skipTo), 255).single()
    ComposedActionRowLikesPlan(row.definingClass, row.name, row.parameterTypes.map(Any::toString), branchAt, skipTo, free)
}

/** [findComposedActionRowLikes], or null with a note, so Hide comments goes in leaving the action row's heart alone. */
internal fun findComposedActionRowLikesOrWarn(): ComposedActionRowLikesPlan? = try {
    findComposedActionRowLikes()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $LIKES_PATCH goes in leaving the heart on a Compose comment's action row alone.")
    null
}

/**
 * Puts a [COMMENT_LIKES_HIDDEN] check in front of the action row's branch on its heart flag: a yes
 * goes where a false flag goes, so the heart isn't drawn and every group the row opens is still
 * closed, as for a row Instagram draws without one.
 */
internal fun hideComposedActionRowLikes(plan: ComposedActionRowLikesPlan) = discovering(LIKES_PATCH) {
    val method = mutableClassDefBy(plan.type).methods.single {
        it.name == plan.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == plan.parameters
    }
    if (method.getInstruction(plan.branchAt).opcode != Opcode.IF_EQZ) refuse("${method.text()} changed before its heart could be hooked")
    method.addInstructions(
        plan.branchAt,
        """
            invoke-static { }, $COMMENT_LIKES_HIDDEN
            move-result v${plan.free}
            if-nez v${plan.free}, :skip
        """,
        ExternalLabel("skip", method.getInstruction(plan.skipTo)),
    )
}
