/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.comment.call
import app.morphe.patches.instagram.misc.comment.code
import app.morphe.patches.instagram.misc.comment.discovering
import app.morphe.patches.instagram.misc.comment.parameters
import app.morphe.patches.instagram.misc.comment.reference
import app.morphe.patches.instagram.misc.comment.refuse
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val BOX_PATCH = "Hide comments"

/** The page name both of the Compose comment sheet's hosts of the comment box load. */
internal const val COMPOSER_PAGE = "comment_composer_page"

/** The comment list's view model, which both hosts are handed. */
internal const val COMMENT_LIST_MODEL = "Lcom/instagram/comments/mvvm/viewmodel/CommentListViewModel;"

private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"

/** Answers a host's test that the box's state is the one you type in: false draws no box. */
internal const val COMPOSER_SHOWN = "$EXTENSION_PACKAGE/feed/CommentBox;->composerShown(I)Z"

/** Asked first thing in the composable drawing the box: true returns before it opens its group. */
internal const val COMPOSER_LEFT_OUT = "$EXTENSION_PACKAGE/feed/CommentBox;->composerLeftOut()Z"

private fun Method.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/**
 * Where the Compose comment sheet decides whether to draw its comment box, and the composable
 * drawing it. Plain text and numbers only.
 *
 * @param state the box's state when there's a box to type in
 * @param checkAt the host's test of the state ([checkRegister] gets the answer), right before the
 *        branch that skips the box
 * @param free a local the check at the composable's start may borrow
 */
internal class ComposedCommentBoxPlan(
    val state: String,
    val checkType: String,
    val checkName: String,
    val checkParameters: List<String>,
    val checkAt: Int,
    val checkRegister: Int,
    val bodyType: String,
    val bodyName: String,
    val bodyParameters: List<String>,
    val free: Int,
)

private fun Method.tests(state: String): List<Int> {
    val code = code()
    return code.indices.filter { code[it].opcode == Opcode.INSTANCE_OF && code[it].reference()?.toString() == state }
}

/** The instruction the branch at [at] of [code] lands on. */
private fun boxBranchTarget(code: List<Instruction>, at: Int): Int {
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    return address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)
}

/**
 * 457 can draw the comment sheet with Compose (#850), where the box sits under the comments in one of
 * two hosts, the only two composables loading [COMPOSER_PAGE] that are handed the comment list's
 * view model. Both read the box's state from it and test it for the one state with a box to type
 * in, the only type both of them test.
 *
 * The host handed the screen's Fragment tests the state once and branches on the answer: a yes
 * loads [COMPOSER_PAGE] and draws the box, a no skips past it the way every other state goes. Its
 * test is answered through [COMPOSER_SHOWN], so a hidden box takes a path Instagram's own code
 * takes.
 *
 * The other host hands the state to a composable that tests it among several, where a no on that
 * test goes on to test the others and ends in a throw, so there's no path there to borrow. The
 * composable it calls for the state with a box, its one call taking that state, asks
 * [COMPOSER_LEFT_OUT] first thing and returns on a yes. Before its group opens it does nothing but
 * null checks, so a return there leaves Compose's groups as balanced as a call that was never
 * made, the way a Compose comment row's likes column is left out.
 */
internal fun BytecodePatchContext.findComposedCommentBox(): ComposedCommentBoxPlan = discovering(BOX_PATCH) {
    val hosts = classesLoadingString(COMPOSER_PAGE).flatMap { it.methods }.filter {
        it.returnType == "V" && it.parameterTypes.any { type -> type.toString() == COMMENT_LIST_MODEL } &&
            loadsString(it, COMPOSER_PAGE)
    }
    if (hosts.size != 2) refuse("expected two composables loading \"$COMPOSER_PAGE\" with the comment list's view model, found ${hosts.size}")
    val checking = hosts.singleOrNull { host -> host.parameterTypes.any { it.toString() == FRAGMENT } }
        ?: refuse("expected one comment box host handed a Fragment")
    val framing = hosts.single { it !== checking }
    val tested = { host: Method -> host.code().filter { it.opcode == Opcode.INSTANCE_OF }.map { it.reference().toString() }.toSet() }
    val state = (tested(checking) intersect tested(framing)).singleOrNull()
        ?: refuse("${checking.text()} and ${framing.text()} don't test one state in common")

    val code = checking.code()
    val checkAt = checking.tests(state).singleOrNull() ?: refuse("${checking.text()} tests $state more than once")
    val register = (code[checkAt] as TwoRegisterInstruction).registerA
    val branch = code.getOrNull(checkAt + 1)
    if (branch?.opcode != Opcode.IF_EQZ || (branch as OneRegisterInstruction).registerA != register) {
        refuse("${checking.text()} doesn't branch on its test of $state")
    }
    if (checkAt + 1 in checking.jumpTargets()) refuse("${checking.text()} jumps onto its branch on $state")
    val skipTo = boxBranchTarget(code, checkAt + 1)
    if ((checkAt + 2 until skipTo).none { stringLoadedAt(code, it) == COMPOSER_PAGE }) {
        refuse("${checking.text()} doesn't load \"$COMPOSER_PAGE\" on a yes to $state")
    }

    val switches = framing.code().mapNotNull { it.call() }.distinctBy { it.toString() }.mapNotNull { call ->
        classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
            it.name == call.name && it.returnType == call.returnType && it.parameterTypes.map(Any::toString) == call.parameters()
        }
    }.filter { it.tests(state).isNotEmpty() }
    val switch = switches.singleOrNull()
        ?: refuse("expected one composable called by ${framing.text()} testing $state, found ${switches.size}")
    val bodies = switch.code().mapNotNull { it.call() }.filter { it.returnType == "V" && state in it.parameters() }
        .distinctBy { it.toString() }
    val call = bodies.singleOrNull() ?: refuse("expected one call taking $state in ${switch.text()}, found ${bodies.size}")
    val body = classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
        it.name == call.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == call.parameters()
    } ?: refuse("no body for $call")
    if (body.implementation == null) refuse("${body.text()} has no code")
    if (0 in body.jumpTargets()) refuse("${body.text()} jumps back to its start")
    if (body.localRegisterCount() < 1) refuse("${body.text()} has no local for the check")
    // Straight code up to the group's start, calling nothing but static void helpers (null checks).
    val bodyCode = body.code()
    val ownTypes = body.parameterTypes.map(Any::toString).toSet()
    val opens = bodyCode.indexOfFirst { it.call() != null && it.opcode != Opcode.INVOKE_STATIC }
    val open = bodyCode.getOrNull(opens)?.call()
    if (open == null || bodyCode[opens].opcode != Opcode.INVOKE_INTERFACE || open.definingClass !in ownTypes ||
        open.parameters() != listOf("I") || open.returnType != "V" ||
        bodyCode.take(opens).any { it is OffsetInstruction || it.call()?.returnType?.let { type -> type != "V" } == true }
    ) refuse("${body.text()} doesn't open its group before anything else")

    ComposedCommentBoxPlan(
        state, checking.definingClass, checking.name, checking.parameterTypes.map(Any::toString), checkAt, register,
        body.definingClass, body.name, body.parameterTypes.map(Any::toString), 0,
    )
}

/** [findComposedCommentBox], or null with a warning, so Hide comments goes in leaving the Compose sheet's box alone. */
internal fun BytecodePatchContext.findComposedCommentBoxOrWarn(): ComposedCommentBoxPlan? = try {
    findComposedCommentBox()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $BOX_PATCH goes in leaving the comment box on the Compose comment sheet alone.")
    null
}

/**
 * Hands the host's test of the box's state to [COMPOSER_SHOWN], whose answer the host's own branch
 * reads, and puts a [COMPOSER_LEFT_OUT] check first in the composable drawing the box. Nothing
 * jumps onto either place (the find makes sure).
 */
internal fun BytecodePatchContext.hideComposedCommentBox(plan: ComposedCommentBoxPlan) = discovering(BOX_PATCH) {
    val check = mutableClassDefBy(plan.checkType).methods.single {
        it.name == plan.checkName && it.returnType == "V" && it.parameterTypes.map(Any::toString) == plan.checkParameters
    }
    val test = check.getInstruction(plan.checkAt)
    if (test.opcode != Opcode.INSTANCE_OF || test.reference()?.toString() != plan.state ||
        (test as TwoRegisterInstruction).registerA != plan.checkRegister
    ) refuse("${check.text()} changed before its comment box could be hooked")
    val answer = if (plan.checkRegister <= 15) {
        "invoke-static { v${plan.checkRegister} }, $COMPOSER_SHOWN"
    } else {
        "invoke-static/range { v${plan.checkRegister} .. v${plan.checkRegister} }, $COMPOSER_SHOWN"
    }
    check.addInstructions(
        plan.checkAt + 1,
        """
            $answer
            move-result v${plan.checkRegister}
        """,
    )

    val body = mutableClassDefBy(plan.bodyType).methods.single {
        it.name == plan.bodyName && it.returnType == "V" && it.parameterTypes.map(Any::toString) == plan.bodyParameters
    }
    body.addInstructionsWithLabels(
        0,
        """
            invoke-static { }, $COMPOSER_LEFT_OUT
            move-result v${plan.free}
            if-eqz v${plan.free}, :draw
            return-void
        """,
        ExternalLabel("draw", body.getInstruction(0)),
    )
}
