/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.comment.arguments
import app.morphe.patches.instagram.misc.comment.call
import app.morphe.patches.instagram.misc.comment.code
import app.morphe.patches.instagram.misc.comment.discovering
import app.morphe.patches.instagram.misc.comment.one
import app.morphe.patches.instagram.misc.comment.parameters
import app.morphe.patches.instagram.misc.comment.reference
import app.morphe.patches.instagram.misc.comment.refuse
import app.morphe.patches.instagram.misc.comment.writes
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val FACEBOOK_ROW_PATCH = "Hide comments"

/** The SettingsStatus flag the comments from Facebook part turns on when it goes in. */
internal const val COMMENT_FACEBOOK_ROW_STATUS = "commentFacebookRow"

/**
 * The key the row opening a post's comments from Facebook ("18 comments from Facebook" in English,
 * #869) starts its id with, which its constructor loads.
 */
internal const val CCP_INFORMATION_ROW = "ccp_information_row"

/** Handed the comment list and that row in place of each of the list's adds of it: adds it, or with the switch on leaves it out. */
internal const val COMMENT_FACEBOOK_ROW_ADD =
    "$EXTENSION_PACKAGE/feed/CommentFacebookRow;->add(Ljava/lang/Object;Ljava/lang/Object;)V"

/** One add of the row: where it is, the call, and the registers it reads, the list then the row. */
internal class CommentFacebookRowAdd(val addAt: Int, val add: String, val list: Int, val row: Int)

/**
 * The view model method building the comment list, the row's type, and each of its adds of the row.
 * Plain text and numbers only, like [CommentAboutRowPlan].
 */
internal class CommentFacebookRowPlan(
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val row: String,
    val adds: List<CommentFacebookRowAdd>,
)

private val FACEBOOK_ROW_ADDS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE_RANGE)
private val FACEBOOK_ROW_RESULTS = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)

private fun Method.facebookRowText() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** A java.util collection's add(Object), the call a list gets its rows by. */
private fun Instruction.isListAdd(): Boolean {
    val call = call() ?: return false
    return opcode in FACEBOOK_ROW_ADDS && call.definingClass.startsWith("Ljava/util/") && call.name == "add" &&
        call.parameters() == listOf("Ljava/lang/Object;") && call.returnType == "Z"
}

/** The first register an invoke reads, its receiver for a constructor. */
private fun Instruction.firstArgument(): Int? = when (this) {
    is FiveRegisterInstruction -> registerC.takeIf { registerCount > 0 }
    is RegisterRangeInstruction -> startRegister.takeIf { registerCount > 0 }
    else -> null
}

/**
 * Finds where [COMMENT_LIST_VIEW_MODEL] adds the row opening a post's comments from Facebook to a
 * comment list (#869; three adds in 457's static A07, the method that also adds the reel row with an
 * (i)). The row is the one class whose constructor loads [CCP_INFORMATION_ROW]. The view model must
 * make it in one method only, and each object of it made there has to go straight from its
 * constructor to the first java.util add after it, which reads the row as its item: no branch or
 * return between them, nothing jumping onto the add or past the constructor, nothing writing the
 * row's register again and nothing reading what the add answered, so the hook can take the add's
 * place. Every refusal happens here, before anything changes.
 */
internal fun BytecodePatchContext.findCommentFacebookRow(): CommentFacebookRowPlan = discovering(FACEBOOK_ROW_PATCH) {
    val row = classesLoadingString(CCP_INFORMATION_ROW)
        .filter { type -> type.methods.any { it.name == "<init>" && loadsString(it, CCP_INFORMATION_ROW) } }
        .map { it.type }.distinct()
        .one("row class whose constructor loads \"$CCP_INFORMATION_ROW\"")
    val model = classDefByOrNull(COMMENT_LIST_VIEW_MODEL) ?: refuse("$COMMENT_LIST_VIEW_MODEL is missing")
    fun makes(instruction: Instruction) =
        instruction.opcode == Opcode.NEW_INSTANCE && (instruction.reference() as? TypeReference)?.type == row
    val builder = model.methods.filter { method -> method.code().any(::makes) }
        .one("$COMMENT_LIST_VIEW_MODEL method making $row")
    val code = builder.code()
    val targets = builder.jumpTargets()
    val adds = code.indices.filter { makes(code[it]) }.map { madeAt ->
        val register = (code[madeAt] as OneRegisterInstruction).registerA
        val builtAt = (madeAt + 1..code.lastIndex).firstOrNull {
            code[it].opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE) &&
                code[it].call()?.let { call -> call.definingClass == row && call.name == "<init>" } == true &&
                code[it].firstArgument() == register
        } ?: refuse("no constructor call of the $row made at $madeAt in ${builder.facebookRowText()}")
        val addAt = (builtAt + 1..code.lastIndex).firstOrNull { code[it].isListAdd() }
            ?: refuse("no add of the $row made at $madeAt in ${builder.facebookRowText()}")
        val read = code[addAt].arguments()
        if (read.size != 2 || read[1] != register) refuse("no add of the $row made at $madeAt in ${builder.facebookRowText()}")
        if ((madeAt until addAt).any { code[it] is OffsetInstruction || !code[it].opcode.canContinue() } ||
            (madeAt + 1 until addAt).any { code[it].writes(register) }
        ) {
            refuse("${builder.facebookRowText()} doesn't go straight from the $row made at $madeAt to its add")
        }
        if (targets.any { it in builtAt + 1..addAt }) {
            refuse("something jumps onto the add of the $row made at $madeAt in ${builder.facebookRowText()}")
        }
        if (code.getOrNull(addAt + 1)?.opcode in FACEBOOK_ROW_RESULTS) {
            refuse("${builder.facebookRowText()} reads what the add of the $row made at $madeAt answered")
        }
        CommentFacebookRowAdd(addAt, code[addAt].call().toString(), read[0], read[1])
    }
    CommentFacebookRowPlan(builder.name, builder.parameterTypes.map(Any::toString), builder.returnType, row, adds)
}

/** [findCommentFacebookRow], or null with a warning, so Hide comments goes in leaving the comments from Facebook row alone. */
internal fun BytecodePatchContext.findCommentFacebookRowOrWarn(): CommentFacebookRowPlan? = try {
    findCommentFacebookRow()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $FACEBOOK_ROW_PATCH goes in leaving the comments from Facebook row alone.")
    null
}

/**
 * Puts a static call of [COMMENT_FACEBOOK_ROW_ADD] with the list and the row in each add's place.
 * Each takes that one instruction's place, the same size, so the other adds stay where the find saw
 * them, anything jumping onto one would still land there (the find makes sure nothing does), and no
 * add's answer was ever read.
 */
internal fun BytecodePatchContext.hideCommentFacebookRow(plan: CommentFacebookRowPlan) = discovering(FACEBOOK_ROW_PATCH) {
    val method = mutableClassDefBy(COMMENT_LIST_VIEW_MODEL).methods.single {
        it.name == plan.name && it.returnType == plan.returnType && it.parameterTypes.map(Any::toString) == plan.parameters
    }
    for (site in plan.adds) {
        val add = method.getInstruction(site.addAt)
        if (!add.isListAdd() || add.call().toString() != site.add || add.arguments() != listOf(site.list, site.row)) {
            refuse("${method.facebookRowText()} changed before its add of the ${plan.row} could be hooked")
        }
    }
    for (site in plan.adds) {
        val add = method.getInstruction(site.addAt)
        val call = if (add is RegisterRangeInstruction) "invoke-static/range { v${site.list} .. v${site.row} }"
            else "invoke-static { v${site.list}, v${site.row} }"
        method.replaceInstruction(site.addAt, "$call, $COMMENT_FACEBOOK_ROW_ADD")
    }
}
