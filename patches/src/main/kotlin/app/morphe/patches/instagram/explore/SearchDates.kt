/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide the Explore grid"

internal const val SEARCH_DATES = "$EXTENSION_PACKAGE/explore/SearchDates;"

/** Handed the list a results grid unit's posts were copied into, before Instagram makes their tiles. */
internal const val KEEP_POSTS = "$SEARCH_DATES->keep(Ljava/util/List;)V"

/** The stub the patch fills with Instagram's own read of a result post's posting time. */
internal const val SEARCH_DATE_READER = "$EXTENSION_PACKAGE/explore/SearchDateReader;"
internal const val TAKEN_AT_STUB = "takenAt"
internal const val TAKEN_AT_SHAPE = "(Ljava/lang/Object;)Ljava/lang/Long;"

/** The model field a post's posting time is read by, through the Java hash of its name. */
internal const val SEARCH_TAKEN_AT = "taken_at"

internal const val RESULTS_SESSION = "Lcom/instagram/common/session/UserSession;"
internal const val RESULTS_SEARCH_CONTEXT = "Lcom/instagram/search/common/analytics/SearchContext;"
private const val LIST = "Ljava/util/List;"
private const val LONG = "Ljava/lang/Long;"

/**
 * The results grid builder (its class, name and parameters), the index the posts filter goes in
 * at and the register of the list it filters, the class of a result post, and Instagram's read of a
 * post's [SEARCH_TAKEN_AT]: the static that hands a post's model tree, and the tree's read of an
 * optional long by its key's hash (both smali references).
 */
internal class SearchDateSites(
    val builderType: String,
    val builderName: String,
    val builderParameters: List<String>,
    val at: Int,
    val list: Int,
    val post: String,
    val tree: String,
    val longRead: String,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private val ADDS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE)
private val INVOKES = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_STATIC, Opcode.INVOKE_DIRECT)
private val LITERALS = setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4)

/**
 * Finds the one instance method loading [END_OF_SERP_RECOMMENDATION] that answers a list and takes
 * [RESULTS_SESSION] first and a [RESULTS_SEARCH_CONTEXT]: the builder making the tiles of a results
 * page's grid unit. It copies the unit's posts into a new list in one loop (next, a cast to the
 * unit's item, that item's post, add), then walks that list to make the tiles; the filter goes
 * right before the walk asks the list for its iterator, where nothing jumps. Then a post's taken_at
 * the way Instagram reads it elsewhere: the one method loading the field's hash that hands a post to
 * a static for its tree and asks the tree for the hash's optional long. Everything the stub calls
 * is public, and the extension carries the stub. Fails before anything changes when any of it isn't
 * so, since that's an update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findSearchDates(): SearchDateSites {
    val builders = classesLoadingString(END_OF_SERP_RECOMMENDATION).flatMap { classDef ->
        classDef.methods.filter { method ->
            val parameters = method.parameterTypes.map(CharSequence::toString)
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == LIST &&
                parameters.firstOrNull() == RESULTS_SESSION && RESULTS_SEARCH_CONTEXT in parameters &&
                loadsString(method, END_OF_SERP_RECOMMENDATION)
        }
    }
    val builder = builders.singleOrNull()
        ?: refuse("expected one results grid builder loading $END_OF_SERP_RECOMMENDATION, found ${builders.size}")
    val where = "${builder.definingClass}->${builder.name}"
    val code = builder.implementation!!.instructions.toList()

    val copies = code.indices.mapNotNull { at -> code.copiedPost(at) }
    val (copyAt, post, list) = copies.singleOrNull()
        ?: refuse("expected $where to copy one grid unit's posts into a list, found ${copies.size}")
    val walks = (copyAt + 1 until code.size).filter { at ->
        code[at].opcode == Opcode.INVOKE_INTERFACE && code[at].calledMethod()?.let {
            it.definingClass == LIST && it.name == "iterator" && it.parameterTypes.isEmpty()
        } == true && (code[at] as FiveRegisterInstruction).registerC == list
    }
    val at = walks.firstOrNull() ?: refuse("$where never walks the list of posts it copied")
    if ((copyAt + 1 until at).any { code[it].writesRegister(list) }) refuse("$where puts something else in the list's register before its walk")
    if (at in builder.jumpTargets()) refuse("something in $where jumps to the walk of its posts")

    val postClass = classDefByOrNull(post)
    if (postClass == null || !AccessFlags.PUBLIC.isSet(postClass.accessFlags)) refuse("the result post $post isn't public")

    val key = SEARCH_TAKEN_AT.hashCode()
    val reads = classesLoading(key.toLong()).flatMap { classDef ->
        classDef.methods.flatMap { method -> method.takenAtReads(post, key) }
    }.distinct()
    val (tree, longRead) = reads.singleOrNull()
        ?: refuse("expected one way to read $SEARCH_TAKEN_AT off $post, found ${reads.size}")
    val treeOwner = classDefByOrNull(tree.definingClass)
    val treeMethod = treeOwner?.methods?.singleOrNull { it.name == tree.name && it.sameDateShape(tree) }
    val treeType = classDefByOrNull(tree.returnType)
    if (treeOwner == null || treeMethod == null || !AccessFlags.PUBLIC.isSet(treeOwner.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(treeMethod.accessFlags) || !AccessFlags.STATIC.isSet(treeMethod.accessFlags)
    ) {
        refuse("$tree isn't a public static")
    }
    if (treeType == null || !AccessFlags.INTERFACE.isSet(treeType.accessFlags) || !AccessFlags.PUBLIC.isSet(treeType.accessFlags) ||
        treeType.methods.none { it.name == longRead.name && it.sameDateShape(longRead) }
    ) {
        refuse("$longRead isn't on a public interface")
    }

    val reader = classDefByOrNull(SEARCH_DATE_READER) ?: refuse("the extension has no $SEARCH_DATE_READER")
    val stub = reader.methods.singleOrNull {
        it.name == TAKEN_AT_STUB && AccessFlags.STATIC.isSet(it.accessFlags) && it.dateShape() == TAKEN_AT_SHAPE
    } ?: refuse("$SEARCH_DATE_READER has no static $TAKEN_AT_STUB$TAKEN_AT_SHAPE")
    if (stub.implementation == null) refuse("$SEARCH_DATE_READER->$TAKEN_AT_STUB has no code to fill")

    return SearchDateSites(
        builder.definingClass, builder.name, builder.parameterTypes.map(CharSequence::toString), at, list,
        post, tree.toString(), longRead.toString(),
    )
}

/**
 * Fills [SEARCH_DATE_READER]'s stub with Instagram's read of a post's taken_at, asked only of a post
 * of its class, and has the results grid builder hand its copied list of posts to [KEEP_POSTS]
 * before it walks it, which takes out the posts dated outside the From and To days while the
 * switch is on.
 */
internal fun BytecodePatchContext.filterSearchDates(sites: SearchDateSites) {
    val builder = mutableClassDefBy(sites.builderType).methods.single {
        it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters
    }
    // Another hook going in first would move the walk.
    val walk = builder.implementation!!.instructions.elementAtOrNull(sites.at)
    if (walk == null || walk.opcode != Opcode.INVOKE_INTERFACE || walk.calledMethod()?.name != "iterator") {
        refuse("${sites.builderType}->${sites.builderName} changed before the posts filter went in")
    }

    // D8 compiles the stub's `return null` into p0 alone, so it gets the two locals it reads in.
    val methods = mutableClassDefBy(SEARCH_DATE_READER).methods
    val original = methods.single { it.name == TAKEN_AT_STUB && it.dateShape() == TAKEN_AT_SHAPE }
    val stub = original.cloneMutable(additionalRegisters = (3 - original.implementation!!.registerCount).coerceAtLeast(0))
    methods.remove(original)
    methods.add(stub)
    stub.addInstructionsWithLabels(
        0,
        """
            instance-of v0, p0, ${sites.post}
            if-eqz v0, :not_a_post
            check-cast p0, ${sites.post}
            invoke-static { p0 }, ${sites.tree}
            move-result-object v0
            const v1, ${SEARCH_TAKEN_AT.hashCode()}
            invoke-interface { v0, v1 }, ${sites.longRead}
            move-result-object v0
            return-object v0
            :not_a_post
            const/4 v0, 0x0
            return-object v0
        """,
    )

    builder.addInstructions(sites.at, "invoke-static/range { v${sites.list} .. v${sites.list} }, $KEEP_POSTS")
}

/**
 * At [at], the copy step of a loop moving a grid unit's posts into a list: a cast of the item to
 * its class, that item's one getter for its post, the post's move into a register and its add to the
 * list. Answers the cast's index, the post's class and the list's register.
 */
private fun List<Instruction>.copiedPost(at: Int): Triple<Int, String, Int>? {
    val cast = getOrNull(at)?.takeIf { it.opcode == Opcode.CHECK_CAST } ?: return null
    val item = (cast as OneRegisterInstruction).registerA
    val itemType = ((cast as ReferenceInstruction).reference as TypeReference).type
    val getter = getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL } ?: return null
    val called = getter.calledMethod() ?: return null
    if (called.definingClass != itemType || called.parameterTypes.isNotEmpty() || !called.returnType.startsWith("L")) return null
    if ((getter as FiveRegisterInstruction).registerCount != 1 || getter.registerC != item) return null
    val moved = getOrNull(at + 2)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return null
    val post = (moved as OneRegisterInstruction).registerA
    val add = getOrNull(at + 3)?.takeIf { it.opcode in ADDS } ?: return null
    val added = add.calledMethod() ?: return null
    if (added.name != "add" || added.parameterTypes.map(CharSequence::toString) != listOf("Ljava/lang/Object;") || added.returnType != "Z") return null
    if ((add as FiveRegisterInstruction).registerCount != 2 || add.registerD != post) return null
    return Triple(at, called.returnType, add.registerC)
}

/**
 * The reads of [key]'s optional long off a [post] in this method: an invoke-static handing the post
 * to a static for its tree, the tree's move into a register, the key loaded and the tree's one
 * method taking an int and answering a Long asked with both.
 */
private fun Method.takenAtReads(post: String, key: Int): List<Pair<MethodReference, MethodReference>> {
    val code = implementation?.instructions?.toList() ?: return emptyList()
    return code.indices.mapNotNull { at ->
        val load = code[at].takeIf { it.opcode in LITERALS && (it as NarrowLiteralInstruction).narrowLiteral == key } ?: return@mapNotNull null
        val tree = code.getOrNull(at - 2)?.takeIf { it.opcode == Opcode.INVOKE_STATIC }?.calledMethod() ?: return@mapNotNull null
        if (tree.parameterTypes.map(CharSequence::toString) != listOf(post) || !tree.returnType.startsWith("L")) return@mapNotNull null
        val moved = code[at - 1].takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return@mapNotNull null
        val ask = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_INTERFACE } ?: return@mapNotNull null
        val read = ask.calledMethod() ?: return@mapNotNull null
        if (read.definingClass != tree.returnType || read.parameterTypes.map(CharSequence::toString) != listOf("I") || read.returnType != LONG) {
            return@mapNotNull null
        }
        val asked = ask as FiveRegisterInstruction
        if (asked.registerCount != 2 || asked.registerC != (moved as OneRegisterInstruction).registerA ||
            asked.registerD != (load as OneRegisterInstruction).registerA
        ) {
            return@mapNotNull null
        }
        tree to read
    }
}

private fun Instruction.calledMethod(): MethodReference? =
    takeIf { it.opcode in INVOKES }?.let { (it as ReferenceInstruction).reference as? MethodReference }

/** Whether this instruction puts a value in [register] (the low half of a wide one included). */
private fun Instruction.writesRegister(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val written = when (this) {
        is OneRegisterInstruction -> registerA
        is TwoRegisterInstruction -> registerA
        else -> return false
    }
    return written == register || opcode.setsWideRegister() && written + 1 == register
}

private fun Method.sameDateShape(other: MethodReference): Boolean =
    returnType == other.returnType && parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun Method.dateShape(): String = parameterTypes.joinToString("", "(", ")") + returnType
