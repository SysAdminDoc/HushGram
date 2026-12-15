/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.comment.STRING
import app.morphe.patches.instagram.misc.comment.arguments
import app.morphe.patches.instagram.misc.comment.call
import app.morphe.patches.instagram.misc.comment.code
import app.morphe.patches.instagram.misc.comment.discovering
import app.morphe.patches.instagram.misc.comment.field
import app.morphe.patches.instagram.misc.comment.one
import app.morphe.patches.instagram.misc.comment.parameters
import app.morphe.patches.instagram.misc.comment.reference
import app.morphe.patches.instagram.misc.comment.refuse
import app.morphe.patches.instagram.misc.comment.writes
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.share.BUTTON_ROLE
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val ABOUT_PATCH = "Hide comments"

/** The SettingsStatus flag the (i) part turns on when it goes in. */
internal const val COMMENT_ABOUT_BUTTON_STATUS = "commentAboutButton"

/** Handed what the row above a sheet's comments explains behind its (i), right after the row reads it: answers it, or null. */
internal const val COMMENT_ABOUT_BUTTON_DISCLOSURE =
    "$EXTENSION_PACKAGE/feed/CommentAboutButton;->disclosure(Ljava/lang/Object;)Ljava/lang/Object;"

/** The comment sheet's view model, a name Redex keeps. */
internal const val COMMENT_LIST_VIEW_MODEL = "Lcom/instagram/comments/mvvm/viewmodel/CommentListViewModel;"

/** What Meta's Kotlin data classes extended up to 457, a name Redex kept. 458's data classes extend Object. */
internal const val DATA_CLASS_SUPER = "Lcom/facebook/kotlin/compilerplugins/dataclassgenerate/superclass/DataClassSuper;"

private fun Method.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** Whether [this] is shaped like one of Meta's Kotlin data classes: see [commentExplanationTypes]. */
private fun ClassDef.isDataClass(): Boolean {
    if (superclass != DATA_CLASS_SUPER && superclass != "Ljava/lang/Object;") return false
    val declared = methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.toSet()
    return declared.containsAll(listOf("equals(Ljava/lang/Object;)Z", "hashCode()I", "toString()Ljava/lang/String;"))
}

/**
 * The row component that draws the (i), its read of the explanation, and the register it goes into.
 * Plain text and numbers only, like [CommentAiLabelPlan].
 */
internal class CommentAboutPlan(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val readAt: Int,
    val field: String,
    val explanation: String,
    val register: Int,
)

/**
 * The types of what a comment sheet's (i) explains: a data class of two strings, its title and its
 * text, that [COMMENT_LIST_VIEW_MODEL] makes and answers from a method of its own (457's A06, making
 * 0RG7; 458's A06, making 0RO7). A data class here extends [DATA_CLASS_SUPER] (up to 457) or Object
 * (458) and declares its own equals, hashCode and toString. Empty when the view model is missing or
 * makes no such thing.
 */
internal fun BytecodePatchContext.commentExplanationTypes(): Set<String> {
    val model = classDefByOrNull(COMMENT_LIST_VIEW_MODEL) ?: return emptySet()
    return model.methods.mapNotNullTo(linkedSetOf()) { method ->
        val type = method.returnType
        val made = method.code().any { it.opcode == Opcode.NEW_INSTANCE && (it.reference() as? TypeReference)?.type == type }
        if (!type.startsWith("L") || !made) return@mapNotNullTo null
        val explanation = classDefByOrNull(type) ?: return@mapNotNullTo null
        val fields = explanation.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
        type.takeIf { explanation.isDataClass() && fields.size == 2 && fields.all { it.type == STRING } }
    }
}

/**
 * Where [method] reads an explanation of [types] from a field of its own class and tests it for
 * null, with nothing in between but loads into other registers (457's 0TQj.A0p: the iget, the
 * button role string, the if-eqz past the (i)).
 */
private fun explanationReadsIn(method: Method, types: Set<String>): List<Int> {
    val code = method.code()
    return code.indices.filter { at ->
        if (code[at].opcode != Opcode.IGET_OBJECT) return@filter false
        val field = code[at].field() ?: return@filter false
        if (field.definingClass != method.definingClass || field.type !in types) return@filter false
        val register = (code[at] as TwoRegisterInstruction).registerA
        val test = (at + 1..minOf(at + 3, code.lastIndex)).firstOrNull { code[it].opcode == Opcode.IF_EQZ } ?: return@filter false
        (code[test] as OneRegisterInstruction).registerA == register &&
            (at + 1 until test).none { between ->
                code[between].opcode.setsRegister() && (code[between] as? OneRegisterInstruction)?.registerA == register
            }
    }
}

/**
 * The methods calling a static one of [loading], the methods loading [BUTTON_ROLE]: 459's Redex
 * moves a button's description and role into shared static helpers (`LX/0C34;->A0y` on 386513489,
 * which the (i) row `LX/0Xb6;->A0o` calls), so a row can set the role without loading it.
 */
private fun BytecodePatchContext.settingRoleThroughHelpers(loading: List<Method>): List<Method> =
    loading.filter { AccessFlags.STATIC.isSet(it.accessFlags) }.flatMap { helper ->
        val parameters = helper.parameterTypes.map(Any::toString)
        classesCalling(helper.definingClass, helper.name, parameters, helper.returnType).flatMap { it.methods }.filter { method ->
            method.code().any { instruction ->
                instruction.call()?.let {
                    it.definingClass == helper.definingClass && it.name == helper.name && it.returnType == helper.returnType &&
                        it.parameterTypes.map(Any::toString) == parameters
                } == true
            }
        }
    }.distinctBy { it.text() }

/**
 * Finds the row above a comment sheet's comments that draws the (i): the one method in the app
 * loading [BUTTON_ROLE] that reads an explanation of a [commentExplanationTypes] type from its own
 * field and tests it, once. Where no method loading the role itself does, the one calling a static
 * helper that loads it ([settingRoleThroughHelpers]). The read's next instruction mustn't be a jump
 * target, since the hook goes in right there. Every refusal happens here, before anything changes.
 */
internal fun BytecodePatchContext.findCommentAbout(): CommentAboutPlan = discovering(ABOUT_PATCH) {
    val types = commentExplanationTypes()
    if (types.isEmpty()) refuse("$COMMENT_LIST_VIEW_MODEL makes no data class of two strings for its (i)")
    val loading = classesLoadingString(BUTTON_ROLE).flatMap { it.methods }.filter { loadsString(it, BUTTON_ROLE) }
    fun reading(rows: List<Method>) = rows.mapNotNull { method -> explanationReadsIn(method, types).singleOrNull()?.let { method to it } }
    val (row, readAt) = reading(loading).ifEmpty { reading(settingRoleThroughHelpers(loading)) }
        .one("row loading \"$BUTTON_ROLE\", itself or through a static helper, that reads and tests the comment sheet's (i) explanation once")
    if (readAt + 1 in row.jumpTargets()) refuse("${row.text()} jumps to right after its read of the (i) explanation")
    val read = row.code()[readAt]
    val field = read.field()!!
    CommentAboutPlan(
        row.definingClass, row.name, row.parameterTypes.map(Any::toString), row.returnType,
        readAt, field.toString(), field.type, (read as TwoRegisterInstruction).registerA,
    )
}

/** [findCommentAbout], or null with a warning, so Hide comments goes in leaving the (i) alone. */
internal fun BytecodePatchContext.findCommentAboutOrWarn(): CommentAboutPlan? = try {
    findCommentAbout()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $ABOUT_PATCH goes in leaving the (i) on comment sheets alone.")
    null
}

/**
 * Hands the explanation to [COMMENT_ABOUT_BUTTON_DISCLOSURE] right after the row reads it and puts
 * the answer, cast back to the explanation's type, in the same register, so on a null the row's own
 * test skips the (i) and the rest of the row is built as before. Nothing jumps onto the hook (the
 * find makes sure).
 */
internal fun BytecodePatchContext.hideCommentAbout(plan: CommentAboutPlan) = discovering(ABOUT_PATCH) {
    val method = mutableClassDefBy(plan.type).methods.single {
        it.name == plan.name && it.returnType == plan.returnType && it.parameterTypes.map(Any::toString) == plan.parameters
    }
    val read = method.getInstruction(plan.readAt)
    if (read.opcode != Opcode.IGET_OBJECT || read.field().toString() != plan.field ||
        (read as TwoRegisterInstruction).registerA != plan.register
    ) refuse("${method.text()} changed before its (i) could be hooked")
    method.addInstructions(
        plan.readAt + 1,
        """
            invoke-static/range { v${plan.register} .. v${plan.register} }, $COMMENT_ABOUT_BUTTON_DISCLOSURE
            move-result-object v${plan.register}
            check-cast v${plan.register}, ${plan.explanation}
        """,
    )
}

/** The key of the row with an (i) a reel's comments can start with, "About comments on this reel" in English. */
internal const val XAR_INFO_ROW = "xar_info_row"

/** Handed the comment list and that row in place of the list's add of it: adds it, or with the switch on leaves it out. */
internal const val COMMENT_ABOUT_ROW_ADD =
    "$EXTENSION_PACKAGE/feed/CommentAboutButton;->aboutRow(Ljava/lang/Object;Ljava/lang/Object;)V"

/**
 * The view model method making a reel's comment list, where it adds the row with an (i), and the
 * registers the add reads: the list, then the row. Plain text and numbers only, like [CommentAboutPlan].
 */
internal class CommentAboutRowPlan(
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val addAt: Int,
    val add: String,
    val list: Int,
    val row: Int,
)

private val ROW_ADDS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE_RANGE)
private val RESULTS = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)

/** A java.util collection's add(Object), the call a list gets its rows by. */
private fun Instruction.isCollectionAdd(): Boolean {
    val call = call() ?: return false
    return opcode in ROW_ADDS && call.definingClass.startsWith("Ljava/util/") && call.name == "add" &&
        call.parameters() == listOf("Ljava/lang/Object;") && call.returnType == "Z"
}

/**
 * Finds where [COMMENT_LIST_VIEW_MODEL] adds the row with an (i) to a reel's comment list (457's
 * A07): the one method of it loading [XAR_INFO_ROW], once. After the key comes the first object of
 * an app class it makes, the row, then the first java.util add, which has to read the row as its
 * item. From the key to that add the code runs straight, nothing jumps into it or onto the add,
 * nothing writes the row's register again and nothing reads what the add answered, so the hook can
 * take the add's place. Every refusal happens here, before anything changes.
 */
internal fun BytecodePatchContext.findCommentAboutRow(): CommentAboutRowPlan = discovering(ABOUT_PATCH) {
    val model = classDefByOrNull(COMMENT_LIST_VIEW_MODEL) ?: refuse("$COMMENT_LIST_VIEW_MODEL is missing")
    val builder = model.methods.filter { loadsString(it, XAR_INFO_ROW) }
        .one("$COMMENT_LIST_VIEW_MODEL method loading \"$XAR_INFO_ROW\"")
    val code = builder.code()
    val keyAt = code.indices.filter { stringLoadedAt(code, it) == XAR_INFO_ROW }
        .one("load of \"$XAR_INFO_ROW\" in ${builder.text()}")
    val madeAt = (keyAt + 1..code.lastIndex).firstOrNull {
        code[it].opcode == Opcode.NEW_INSTANCE && !(code[it].reference() as TypeReference).type.startsWith("Ljava/")
    } ?: refuse("no row made after \"$XAR_INFO_ROW\" in ${builder.text()}")
    val row = (code[madeAt] as OneRegisterInstruction).registerA
    val addAt = (madeAt + 1..code.lastIndex).firstOrNull { code[it].isCollectionAdd() }
        ?: refuse("no add of the row made after \"$XAR_INFO_ROW\" in ${builder.text()}")
    val read = code[addAt].arguments()
    if (read.size != 2 || read[1] != row) refuse("no add of the row made after \"$XAR_INFO_ROW\" in ${builder.text()}")
    if ((keyAt until addAt).any { code[it] is OffsetInstruction || !code[it].opcode.canContinue() } ||
        (madeAt + 1 until addAt).any { code[it].writes(row) }
    ) {
        refuse("${builder.text()} doesn't go straight from \"$XAR_INFO_ROW\" to its add of the row")
    }
    if (builder.jumpTargets().any { it in keyAt + 1..addAt }) {
        refuse("something jumps between \"$XAR_INFO_ROW\" and its add of the row in ${builder.text()}")
    }
    if (code.getOrNull(addAt + 1)?.opcode in RESULTS) refuse("${builder.text()} reads what the add of the row answered")
    CommentAboutRowPlan(
        builder.name, builder.parameterTypes.map(Any::toString), builder.returnType,
        addAt, code[addAt].call().toString(), read[0], read[1],
    )
}

/** [findCommentAboutRow], or null with a warning, so Hide comments goes in leaving the reel row alone. */
internal fun BytecodePatchContext.findCommentAboutRowOrWarn(): CommentAboutRowPlan? = try {
    findCommentAboutRow()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $ABOUT_PATCH goes in leaving the row with an (i) in reels' comments alone.")
    null
}

/**
 * Puts a static call of [COMMENT_ABOUT_ROW_ADD] with the list and the row in the add's place. It
 * takes that one instruction's place, so anything jumping onto it would still land there (the find
 * makes sure nothing does), and the add's answer was never read.
 */
internal fun BytecodePatchContext.hideCommentAboutRow(plan: CommentAboutRowPlan) = discovering(ABOUT_PATCH) {
    val method = mutableClassDefBy(COMMENT_LIST_VIEW_MODEL).methods.single {
        it.name == plan.name && it.returnType == plan.returnType && it.parameterTypes.map(Any::toString) == plan.parameters
    }
    val add = method.getInstruction(plan.addAt)
    if (!add.isCollectionAdd() || add.call().toString() != plan.add || add.arguments() != listOf(plan.list, plan.row)) {
        refuse("${method.text()} changed before its add of the row with an (i) could be hooked")
    }
    val call = if (add is RegisterRangeInstruction) "invoke-static/range { v${plan.list} .. v${plan.row} }"
        else "invoke-static { v${plan.list}, v${plan.row} }"
    method.replaceInstruction(plan.addAt, "$call, $COMMENT_ABOUT_ROW_ADD")
}
