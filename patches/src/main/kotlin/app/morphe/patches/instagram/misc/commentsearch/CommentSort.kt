/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.commentsearch

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.feed.comments.COMMENT_LIST_VIEW_MODEL
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val COMMENT_SORT_STATUS = "commentSort"

internal const val COMMENT_SORT = "$EXTENSION_PACKAGE/comment/CommentSort;"
internal const val COMMENT_SORT_NATIVE = "$EXTENSION_PACKAGE/comment/CommentSortNative;"

/** Handed each comment as Instagram makes its row. */
internal const val COMMENT_SORT_SEEN = "$COMMENT_SORT->comment(Ljava/lang/Object;)V"

/** Handed a comments sheet's rows before the sheet keeps them, answering them in order. */
internal const val COMMENT_SORT_ROWS = "$COMMENT_SORT->rows(Ljava/util/List;)Ljava/util/List;"

/**
 * A string only the method making a comment's row loads: the name of the error it logs when a
 * reply's photo comes without its overlay. Instagram's own, kept as it logs it.
 */
internal const val COMMENT_ROW_MARK = "photo_comment_child_missing_overlay_info"

/** The coroutine step that copies the comment sheet's rows, a name Redex keeps. */
internal const val COMMENT_ROW_MODELS = "Lcom/instagram/comments/mvvm/viewmodel/CommentListViewModel\$rowModels\$1;"

private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val TREE = "Lcom/facebook/pando/TreeJNI;"
private const val LIST = "Ljava/util/List;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val PATCH = "Search comments"

/** The comment fields the sort reads, by their names in the server's model, and what each getter answers. */
private val SORT_FIELDS = listOf(
    Triple("pk", "pk", STRING),
    Triple("likes", "comment_like_count", "Ljava/lang/Integer;"),
    Triple("pinned", "is_pinned", "Ljava/lang/Boolean;"),
    Triple("parent", "parent_comment_id", STRING),
)

/**
 * Where Sort comments by likes (#994) goes in: the method making a comment's row ([builder], static,
 * taking the session first and the comment second), the comment's interface [comment] with its
 * getters by the extension stub that reads each, the rows' common class [row] and its key [key], the
 * sheet state's list of rows [rows], and the view model's method [writer] building that list. [tree]
 * is the comment's tree-backed class, whose getters Giveaway odds (#1053) finds its own reads by.
 */
internal class CommentSortSites(
    val builder: MethodReference,
    val comment: String,
    val getters: Map<String, String>,
    val row: String,
    val key: FieldReference,
    val rows: FieldReference,
    val writer: MethodReference,
    val tree: String,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds everything Sort comments by likes needs before anything changes. The comment row builder
 * is the one static method loading [COMMENT_ROW_MARK] that takes the session and then the comment.
 * A row it answers extends the rows' common class, whose one String field is the key every row
 * passes to its constructor: a comment row's is the comment's id, and a View replies line's starts
 * with its comment's id. The comment's getters are found on its tree-backed class by the hash of
 * each field's name, as Instagram's models read them, and must be on the interface too. The sheet's
 * list of rows is the List field [COMMENT_ROW_MODELS] reads and walks with an iterator, casting
 * each item to the rows' class, and the list is built in the one method of the view model that
 * writes that field without reading it (the others copy it from the sheet's last state).
 */
internal fun findCommentSort(): CommentSortSites {
    for ((stub, _, returns) in SORT_FIELDS) requireStub(stub, returns)
    requireStub("key", STRING)
    val sort = classDefByOrNull(COMMENT_SORT) ?: refuse("$COMMENT_SORT isn't in the extension")
    for (hook in listOf(COMMENT_SORT_SEEN, COMMENT_SORT_ROWS)) {
        val shape = hook.substringAfter("->")
        if (sort.methods.none { AccessFlags.STATIC.isSet(it.accessFlags) && "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == shape }) {
            refuse("$COMMENT_SORT has no $shape")
        }
    }

    val builders = classesLoadingString(COMMENT_ROW_MARK).flatMap { it.methods }.filter { method ->
        val parameters = method.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(method.accessFlags) && parameters.size >= 2 && parameters[0] == USER_SESSION &&
            method.returnType.startsWith("L") && method.returnType != OBJECT && loads(method, COMMENT_ROW_MARK)
    }
    val builder = builders.singleOrNull()
        ?: refuse("expected one comment row builder loading $COMMENT_ROW_MARK, found ${builders.size}")
    val commentType = builder.parameterTypes[1].toString()
    val comment = classDefByOrNull(commentType) ?: refuse("$commentType isn't in this build")
    if (!AccessFlags.INTERFACE.isSet(comment.accessFlags) || !AccessFlags.PUBLIC.isSet(comment.accessFlags)) {
        refuse("$commentType, the comment the row builder takes, isn't a public interface")
    }

    val rowType = classDefByOrNull(builder.returnType) ?: refuse("${builder.returnType} isn't in this build")
    val base = rowType.superclass?.let { classDefByOrNull(it) } ?: refuse("${rowType.type} has no superclass in this build")
    val keys = base.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == STRING }
    val key = keys.singleOrNull() ?: refuse("expected one String field on ${base.type}, the rows' key, found ${keys.size}")
    if (!AccessFlags.PUBLIC.isSet(base.accessFlags) || !AccessFlags.PUBLIC.isSet(key.accessFlags)) {
        refuse("${base.type}'s key isn't public")
    }
    if (base.methods.none { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf(STRING) }) {
        refuse("${base.type} isn't built from its key")
    }

    val trees = mutableListOf<String>()
    classDefForEach { classDef -> if (commentType in classDef.interfaces && treeBacked(classDef.superclass)) trees += classDef.type }
    val tree = trees.singleOrNull() ?: refuse("expected one tree-backed class behind $commentType, found ${trees.size}")
    val getters = SORT_FIELDS.associate { (stub, field, returns) ->
        val getter = pandoGetter(PATCH, tree, field, returns)
        if (comment.methods.none { it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
            refuse("$commentType has no getter ${getter.name} for $field")
        }
        stub to getter.name
    }

    val rows = rowsField(base.type)
    val viewModel = classDefByOrNull(COMMENT_LIST_VIEW_MODEL) ?: refuse("$COMMENT_LIST_VIEW_MODEL isn't in this build")
    val writers = viewModel.methods.filter { method ->
        val code = method.readOnly().implementation?.instructions ?: return@filter false
        code.any { it.touches(rows, Opcode.IPUT_OBJECT) } && code.none { it.touches(rows, Opcode.IGET_OBJECT) }
    }
    val writer = writers.singleOrNull()
        ?: refuse("expected one method of $COMMENT_LIST_VIEW_MODEL building the sheet's rows, found ${writers.size}")
    return CommentSortSites(builder.reference(), commentType, getters, base.type, key.reference(), rows, writer.reference(), tree)
}

/** [findCommentSort], or null with a note, so Search comments goes in without the sort. */
internal fun findCommentSortOrWarn(): CommentSortSites? = try {
    findCommentSort()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $PATCH goes in without Sort comments by likes.")
    null
}

/**
 * Fills the extension's readers, hands each comment to [COMMENT_SORT_SEEN] first thing in the row
 * builder, while its parameter is still the comment, and each list of rows the view model builds to
 * [COMMENT_SORT_ROWS] right before the sheet's state keeps it, at the write's own label so a branch
 * onto the write runs it too. The extension answers the same list when the switch is off.
 */
internal fun applyCommentSort(sites: CommentSortSites) {
    for ((stub, getter) in sites.getters) {
        val returns = SORT_FIELDS.single { it.first == stub }.third
        fillStub(COMMENT_SORT_NATIVE, stub, returns, 2, """
            instance-of v0, p0, ${sites.comment}
            if-eqz v0, :none
            check-cast p0, ${sites.comment}
            invoke-interface { p0 }, ${sites.comment}->$getter()$returns
            move-result-object p0
            return-object p0
            :none
            const/4 v0, 0x0
            return-object v0
        """)
    }
    fillStub(COMMENT_SORT_NATIVE, "key", STRING, 2, """
        instance-of v0, p0, ${sites.row}
        if-eqz v0, :none
        check-cast p0, ${sites.row}
        iget-object p0, p0, ${sites.key}
        return-object p0
        :none
        const/4 v0, 0x0
        return-object v0
    """)

    val builder = mutableClassDefBy(sites.builder.definingClass).methods.single { it.matches(sites.builder) }
    builder.addInstructions(0, "invoke-static/range { p1 .. p1 }, $COMMENT_SORT_SEEN")

    val writer = mutableClassDefBy(sites.writer.definingClass).methods.single { it.matches(sites.writer) }
    val code = writer.implementation!!.instructions.toList()
    code.indices.reversed().filter { code[it].touches(sites.rows, Opcode.IPUT_OBJECT) }.forEach { at ->
        val list = (code[at] as TwoRegisterInstruction).registerA
        writer.addInstructionsAtControlFlowLabel(at, """
            invoke-static/range { v$list .. v$list }, $COMMENT_SORT_ROWS
            move-result-object v$list
        """)
    }
}

/**
 * The sheet state's list of rows: the one List field [COMMENT_ROW_MODELS]'s step reads and then walks
 * with an iterator before the register holding it is written again, in a step that casts to [row].
 */
private fun rowsField(row: String): FieldReference {
    val step = classDefByOrNull(COMMENT_ROW_MODELS)?.methods?.singleOrNull { it.name == "invokeSuspend" }
        ?: refuse("$COMMENT_ROW_MODELS has no invokeSuspend in this build")
    val code = step.readOnly().implementation?.instructions?.toList().orEmpty()
    if (code.none { it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.toString() == row }) {
        refuse("$COMMENT_ROW_MODELS never casts to $row")
    }
    val fields = code.indices.mapNotNull { at ->
        val read = code[at]
        if (read.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
        val field = (read as ReferenceInstruction).reference as FieldReference
        if (field.type != LIST || field.definingClass == COMMENT_ROW_MODELS) return@mapNotNull null
        field.takeIf { walked(code, at + 1, (read as TwoRegisterInstruction).registerA) }
    }.distinctBy { it.toString() }
    return fields.singleOrNull()
        ?: refuse("expected one list of rows walked in $COMMENT_ROW_MODELS, found ${fields.size}")
}

/** Whether [register] gets an iterator asked of it from [from] on, before anything writes it again or the code branches. */
private fun walked(code: List<Instruction>, from: Int, register: Int): Boolean {
    for (at in from until code.size) {
        val step = code[at]
        val called = (step as? ReferenceInstruction)?.reference as? MethodReference
        if (called?.name == "iterator" && called.parameterTypes.isEmpty() && (step as? FiveRegisterInstruction)?.registerC == register) {
            return true
        }
        if (step is OffsetInstruction || step.opcode.name.startsWith("RETURN")) return false
        if (step.opcode.setsRegister() && (step as? OneRegisterInstruction)?.registerA == register) return false
    }
    return false
}

private fun requireStub(name: String, returns: String) {
    val native = classDefByOrNull(COMMENT_SORT_NATIVE) ?: refuse("$COMMENT_SORT_NATIVE isn't in the extension")
    if (native.methods.none { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT) }) {
        refuse("$COMMENT_SORT_NATIVE has no $name(Object)$returns")
    }
}

/** Whether [type]'s superclass chain reaches Pando's tree. */
private fun treeBacked(type: String?): Boolean {
    var parent = type
    val seen = mutableSetOf<String>()
    while (parent != null && seen.add(parent)) {
        if (parent == TREE) return true
        parent = classDefByOrNull(parent)?.superclass
    }
    return false
}

private fun loads(method: Method, string: String): Boolean {
    val code = method.readOnly().implementation?.instructions?.toList() ?: return false
    return code.indices.any { stringLoadedAt(code, it) == string }
}

private fun Instruction.touches(field: FieldReference, opcode: Opcode): Boolean =
    this.opcode == opcode && ((this as ReferenceInstruction).reference as FieldReference).toString() == field.toString()

private fun Method.reference(): MethodReference =
    com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(definingClass, name, parameterTypes, returnType)

private fun com.android.tools.smali.dexlib2.iface.Field.reference(): FieldReference =
    com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(definingClass, name, type)

private fun Method.matches(reference: MethodReference): Boolean =
    name == reference.name && returnType == reference.returnType &&
        parameterTypes.map(CharSequence::toString) == reference.parameterTypes.map(CharSequence::toString)
