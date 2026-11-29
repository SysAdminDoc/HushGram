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
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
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

/** A string the class holding the For you tab's list loads: the surface name of a search's top results. */
internal const val TOP_SERP = "top_serp"

/** Handed the sections a keyword search's For you tab was built into, and answers the sections it shows. */
internal const val KEEP_SECTIONS = "$SEARCH_DATES->keepSections(Ljava/util/List;)Ljava/util/List;"

/** The stub the patch fills with the For you tab's read of a tile's post, dated through [TAKEN_AT_STUB]. */
internal const val TILE_TAKEN_AT_STUB = "tileTakenAt"

/** The stub the patch fills with the read of a For you section's tiles. */
internal const val SECTION_TILES_STUB = "sectionTiles"
internal const val SECTION_TILES_SHAPE = "(Ljava/lang/Object;)Ljava/util/List;"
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
 * The For you tab's section builder (its class, name and parameters), the index of its one return
 * and the register that return answers, the section class's tiles field, and the post field of each
 * kind of tile the tab's setter reads a post off (smali field references), in the order it reads them.
 */
internal class SearchTileSites(
    val builderType: String,
    val builderName: String,
    val builderParameters: List<String>,
    val at: Int,
    val sections: Int,
    val tiles: String,
    val posts: List<String>,
)

/**
 * A keyword search's For you tab comes from the search repository, not the results grid builder
 * [findSearchDates] hooks, so on 457 that builder never sees it. Its view model builds the tab into
 * sections (a row of the grid, a row of accounts, of audio, of tags), each holding its tiles and
 * their places in the row worked out already, and the grid and its cells are both read off that
 * list of sections. So the filter goes where the builder answers them.
 *
 * Finds the one instance method taking a list and a boolean and answering nothing, in a class
 * loading [TOP_SERP], that reads a [post] off the list's tiles: the view model's setter for the
 * tab's clips viewer, which tells each kind of tile apart with instance-of, casts it and reads its
 * post field. Each kind's field has to be a public instance field of a public class, since the tile
 * stub reads it too. Then, in that class, the one static loading [TOP_SERP] that takes the class and
 * answers a list: the section builder. Its first parameter is a section, whose one instance list
 * field (public, of a public class, and read by the builder) holds its tiles. The filter goes in
 * before the builder's one return, where nothing may jump. Fails before anything changes when any of
 * it isn't so.
 */
internal fun BytecodePatchContext.findSearchTiles(post: String): SearchTileSites {
    val setters = classesLoadingString(TOP_SERP).flatMap { classDef ->
        classDef.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(CharSequence::toString) == listOf(LIST, "Z") &&
                method.tilePostReads(post).isNotEmpty()
        }.map { classDef to it }
    }
    val (model, setter) = setters.singleOrNull() ?: refuse(
        "expected one For you list setter reading $post off its tiles in a class loading $TOP_SERP, found ${setters.size}",
    )
    val reads = setter.tilePostReads(post)
    for (read in reads) {
        val owner = classDefByOrNull(read.definingClass)
        val field = owner?.fields?.singleOrNull { it.name == read.name && it.type == read.type }
        if (owner == null || field == null || !AccessFlags.PUBLIC.isSet(owner.accessFlags) ||
            !AccessFlags.PUBLIC.isSet(field.accessFlags) || AccessFlags.STATIC.isSet(field.accessFlags)
        ) {
            refuse("the tile post $read isn't a public field")
        }
    }

    val builders = model.methods.filter { method ->
        val parameters = method.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == LIST && model.type in parameters &&
            parameters.first().startsWith("L") && loadsString(method, TOP_SERP)
    }
    val builder = builders.singleOrNull()
        ?: refuse("expected one For you section builder in ${model.type} loading $TOP_SERP, found ${builders.size}")
    val where = "${builder.definingClass}->${builder.name}"
    val code = builder.implementation!!.instructions.toList()
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    val at = returns.singleOrNull() ?: refuse("expected $where to answer its sections once, found ${returns.size} returns")
    if (at in builder.jumpTargets()) refuse("something in $where jumps to its return")

    val section = builder.parameterTypes.first().toString()
    val sectionClass = classDefByOrNull(section)
    val lists = sectionClass?.fields?.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == LIST }.orEmpty()
    val tiles = lists.singleOrNull()
    if (sectionClass == null || tiles == null || !AccessFlags.PUBLIC.isSet(sectionClass.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(tiles.accessFlags)
    ) {
        refuse("the section $section has no one public list of tiles, found ${lists.size} lists")
    }
    val tilesField = "$section->${tiles.name}:$LIST"
    val readsTiles = code.any {
        it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).toString() == tilesField
    }
    if (!readsTiles) refuse("$where never reads $tilesField")

    val reader = classDefByOrNull(SEARCH_DATE_READER) ?: refuse("the extension has no $SEARCH_DATE_READER")
    val stub = reader.methods.singleOrNull {
        it.name == TILE_TAKEN_AT_STUB && AccessFlags.STATIC.isSet(it.accessFlags) && it.dateShape() == TAKEN_AT_SHAPE
    } ?: refuse("$SEARCH_DATE_READER has no static $TILE_TAKEN_AT_STUB$TAKEN_AT_SHAPE")
    if (stub.implementation == null) refuse("$SEARCH_DATE_READER->$TILE_TAKEN_AT_STUB has no code to fill")
    val sectionStub = reader.methods.singleOrNull {
        it.name == SECTION_TILES_STUB && AccessFlags.STATIC.isSet(it.accessFlags) && it.dateShape() == SECTION_TILES_SHAPE
    } ?: refuse("$SEARCH_DATE_READER has no static $SECTION_TILES_STUB$SECTION_TILES_SHAPE")
    if (sectionStub.implementation == null) refuse("$SEARCH_DATE_READER->$SECTION_TILES_STUB has no code to fill")

    return SearchTileSites(
        builder.definingClass, builder.name, builder.parameterTypes.map(CharSequence::toString), at,
        (code[at] as OneRegisterInstruction).registerA, tilesField, reads.map { it.toString() },
    )
}

/**
 * Fills [SEARCH_DATE_READER]'s tile stub with the setter's own read of a tile's post, one kind of
 * tile after another, handed to the post stub [filterSearchDates] fills, and its section stub with
 * the read of a section's tiles, and has the section builder hand the sections it answers to
 * [KEEP_SECTIONS] and answer what that keeps instead.
 */
internal fun BytecodePatchContext.filterSearchTiles(sites: SearchTileSites) {
    val builder = mutableClassDefBy(sites.builderType).methods.single {
        it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters
    }
    // Another hook going in first would move the return.
    val answer = builder.implementation!!.instructions.elementAtOrNull(sites.at)
    if (answer == null || answer.opcode != Opcode.RETURN_OBJECT || (answer as OneRegisterInstruction).registerA != sites.sections) {
        refuse("${sites.builderType}->${sites.builderName} changed before the For you filter went in")
    }

    // D8 compiles each stub's `return null` into p0 alone, so each gets the local it reads into.
    val methods = mutableClassDefBy(SEARCH_DATE_READER).methods
    val original = methods.single { it.name == TILE_TAKEN_AT_STUB && it.dateShape() == TAKEN_AT_SHAPE }
    val stub = original.cloneMutable(additionalRegisters = (2 - original.implementation!!.registerCount).coerceAtLeast(0))
    methods.remove(original)
    methods.add(stub)
    val kinds = sites.posts.withIndex().joinToString("\n") { (at, field) ->
        val kind = field.substringBefore("->")
        """
            instance-of v0, p0, $kind
            if-eqz v0, :not_kind_$at
            check-cast p0, $kind
            iget-object v0, p0, $field
            invoke-static { v0 }, $SEARCH_DATE_READER->$TAKEN_AT_STUB$TAKEN_AT_SHAPE
            move-result-object v0
            return-object v0
            :not_kind_$at
        """.trimIndent()
    }
    stub.addInstructionsWithLabels(0, "$kinds\nconst/4 v0, 0x0\nreturn-object v0")

    val section = sites.tiles.substringBefore("->")
    val originalSection = methods.single { it.name == SECTION_TILES_STUB && it.dateShape() == SECTION_TILES_SHAPE }
    val sectionStub = originalSection.cloneMutable(
        additionalRegisters = (2 - originalSection.implementation!!.registerCount).coerceAtLeast(0),
    )
    methods.remove(originalSection)
    methods.add(sectionStub)
    sectionStub.addInstructionsWithLabels(
        0,
        """
            instance-of v0, p0, $section
            if-eqz v0, :not_a_section
            check-cast p0, $section
            iget-object v0, p0, ${sites.tiles}
            return-object v0
            :not_a_section
            const/4 v0, 0x0
            return-object v0
        """,
    )

    builder.addInstructions(
        sites.at,
        """
            invoke-static/range { v${sites.sections} .. v${sites.sections} }, $KEEP_SECTIONS
            move-result-object v${sites.sections}
        """,
    )
}

/**
 * The post fields this method reads off a tile it told apart first: an instance-of of a register
 * against a class, an if-eqz on its answer, a check-cast of that register to the class, then an
 * iget-object of the class's [post] field off it. Distinct, in the order they're read.
 */
private fun Method.tilePostReads(post: String): List<FieldReference> {
    val code = implementation?.instructions?.toList() ?: return emptyList()
    return code.indices.mapNotNull { at ->
        val test = code[at].takeIf { it.opcode == Opcode.INSTANCE_OF } ?: return@mapNotNull null
        val kind = ((test as ReferenceInstruction).reference as TypeReference).type
        val tile = (test as TwoRegisterInstruction).registerB
        val branch = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.IF_EQZ } ?: return@mapNotNull null
        if ((branch as OneRegisterInstruction).registerA != test.registerA) return@mapNotNull null
        val cast = code.getOrNull(at + 2)?.takeIf { it.opcode == Opcode.CHECK_CAST } ?: return@mapNotNull null
        if ((cast as OneRegisterInstruction).registerA != tile || ((cast as ReferenceInstruction).reference as TypeReference).type != kind) {
            return@mapNotNull null
        }
        val read = code.getOrNull(at + 3)?.takeIf { it.opcode == Opcode.IGET_OBJECT } ?: return@mapNotNull null
        val field = (read as ReferenceInstruction).reference as FieldReference
        field.takeIf { (read as TwoRegisterInstruction).registerB == tile && it.definingClass == kind && it.type == post }
    }.distinct()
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
