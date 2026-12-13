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
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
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
private const val ITERATOR = "Ljava/util/Iterator;"

/** A string the class holding the For you tab's list loads: the surface name of a search's top results. */
internal const val TOP_SERP = "top_serp"

/** Handed the sections a keyword search's For you tab was built into, and answers the sections it shows. */
internal const val KEEP_SECTIONS = "$SEARCH_DATES->keepSections(Ljava/util/List;)Ljava/util/List;"

/** The stub the patch fills with the For you tab's read of a tile's post, dated through [TAKEN_AT_STUB]. */
internal const val TILE_TAKEN_AT_STUB = "tileTakenAt"

/** The stub the patch fills with the read of a For you section's tiles. */
internal const val SECTION_TILES_STUB = "sectionTiles"
internal const val SECTION_TILES_SHAPE = "(Ljava/lang/Object;)Ljava/util/List;"

/** The stub the patch fills with the read of a tile's place in its For you section and its size. */
internal const val TILE_PLACE_STUB = "tilePlace"
internal const val TILE_PLACE_SHAPE = "(Ljava/lang/Object;Ljava/lang/Object;)[I"

/** The stub the patch fills with Instagram's making of a tile's place in a section. */
internal const val CELL_STUB = "cell"
internal const val CELL_SHAPE = "(II)Ljava/lang/Object;"

/** The stub the patch fills with Instagram's making of a For you section. */
internal const val SECTION_STUB = "section"
internal const val SECTION_SHAPE = "(Ljava/lang/Object;Ljava/util/List;Ljava/util/Map;I)Ljava/lang/Object;"

/** The For you stubs, each with its shape. */
internal val TILE_STUBS = listOf(
    TILE_TAKEN_AT_STUB to TAKEN_AT_SHAPE,
    SECTION_TILES_STUB to SECTION_TILES_SHAPE,
    TILE_PLACE_STUB to TILE_PLACE_SHAPE,
    CELL_STUB to CELL_SHAPE,
    SECTION_STUB to SECTION_SHAPE,
)

private const val LONG = "Ljava/lang/Long;"
private const val MAP = "Ljava/util/Map;"

/** What a tile's size is made from: four whole numbers and its aspect ratio. */
private val SIZE_PARTS = listOf("I", "I", "I", "I", "F")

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
private val STORES = setOf(
    Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
)

/**
 * Finds the one instance method loading [END_OF_SERP_RECOMMENDATION] that answers a list and takes
 * [RESULTS_SESSION] first and a [RESULTS_SEARCH_CONTEXT]: the builder making the tiles of a results
 * page's grid unit. It copies the unit's posts into a new list in one loop (next, a cast to the
 * unit's item, that item's post, add; 458 has one static do the first three), then walks that list
 * to make the tiles; the filter goes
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

    val copies = code.indices.mapNotNull { at -> copiedPost(code, at) }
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
 * Then what the filter needs to make a section again with fewer tiles, as smali references: the
 * tile class, the section's read of a tile's place, the place class with its row and column fields,
 * the tile's size field with the size's rows tall and columns wide fields, and the section's
 * constructor with, for each of its parameters, [LIST] for the tiles, [MAP] for their places, `I`
 * for its rows, or the section field holding that part of the section it's made like.
 */
internal class SearchTileSites(
    val builderType: String,
    val builderName: String,
    val builderParameters: List<String>,
    val at: Int,
    val sections: Int,
    val tiles: String,
    val posts: List<String>,
    val tile: String,
    val place: String,
    val cell: String,
    val row: String,
    val column: String,
    val size: String,
    val tall: String,
    val wide: String,
    val made: String,
    val madeFrom: List<String>,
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
 * before the builder's one return, where nothing may jump.
 *
 * A section holding some posts out of range is made again with only the rest, so the finder also
 * reads how Instagram makes and lays out a section: its one public constructor, from its tiles, a
 * map of their places, its rows and parts it keeps in public fields; its one public read of a
 * tile's place, a class made from a row and a column; and the tile class's one size, whose third
 * and fourth numbers are the rows it's tall and the columns it's wide. Fails before anything
 * changes when any of it isn't so.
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

    // How a section is made: from its tiles, their places, its rows and the parts of the section it's
    // made like, each kept in a field, so the stub can make one with fewer tiles.
    val inits = sectionClass.methods.filter { it.name == "<init>" }
    val init = inits.singleOrNull() ?: refuse("expected one constructor in the section $section, found ${inits.size}")
    val parts = init.parameterTypes.map(CharSequence::toString)
    val kept = init.storedParameters(section)
    if (!AccessFlags.PUBLIC.isSet(init.accessFlags) || parts.size > 11 || parts.count { it == LIST } != 1 ||
        parts.count { it == MAP } != 1 || parts.count { it == "I" } != 1 || parts.any { it != "I" && !it.startsWith("L") } ||
        kept[parts.indexOf(LIST)]?.toString() != tilesField
    ) {
        refuse("the section $section isn't made public from its tiles, their places and its rows, but from $parts")
    }
    val madeFrom = parts.mapIndexed { index, part ->
        if (part == LIST || part == MAP || part == "I") return@mapIndexed part
        val field = sectionClass.publicField(kept[index]) ?: refuse("the section $section keeps the $part it's made from in no public field")
        "$section->${field.name}:${field.type}"
    }

    // Where a tile sits: the section's one public read of a tile's place, a place made public from a
    // row and a column it keeps in public fields.
    val places = sectionClass.methods.filter { method ->
        method.name != "<init>" && !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 1 &&
            method.parameterTypes.first().toString().isModelClass() && method.returnType.isModelClass()
    }
    val place = places.singleOrNull()
    if (place == null || !AccessFlags.PUBLIC.isSet(place.accessFlags)) {
        refuse("expected one public read of a tile's place in the section $section, found ${places.size}")
    }
    val cell = place.returnType
    val cellClass = classDefByOrNull(cell)
    val cellInit = cellClass?.methods?.singleOrNull { it.name == "<init>" }
    val cellKept = cellInit?.storedParameters(cell).orEmpty()
    val row = cellClass?.publicField(cellKept.getOrNull(0), "I")
    val column = cellClass?.publicField(cellKept.getOrNull(1), "I")
    if (cellClass == null || !AccessFlags.PUBLIC.isSet(cellClass.accessFlags) || cellInit == null ||
        !AccessFlags.PUBLIC.isSet(cellInit.accessFlags) || cellInit.parameterTypes.map(CharSequence::toString) != listOf("I", "I") ||
        row == null || column == null
    ) {
        refuse("the place $cell isn't made public from a row and a column it keeps in public fields")
    }

    // How big a tile is: the one public field of the tile class holding a size made from four whole
    // numbers and an aspect ratio, the third its rows tall and the fourth its columns wide (-1 for
    // the whole row), which is how Instagram's own packing of a section reads it.
    val tile = place.parameterTypes.first().toString()
    val tileClass = classDefByOrNull(tile)
    val sizes = tileClass?.fields?.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type.isModelClass() &&
            classDefByOrNull(field.type)?.methods?.any { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == SIZE_PARTS } == true
    }.orEmpty()
    val size = sizes.singleOrNull()
    val sizeClass = size?.let { classDefByOrNull(it.type) }
    val sizeKept = sizeClass?.let { found ->
        found.methods.singleOrNull { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == SIZE_PARTS }
            ?.storedParameters(found.type)
    }.orEmpty()
    val tall = sizeClass?.publicField(sizeKept.getOrNull(2), "I")
    val wide = sizeClass?.publicField(sizeKept.getOrNull(3), "I")
    if (tileClass == null || !AccessFlags.PUBLIC.isSet(tileClass.accessFlags) || size == null ||
        !AccessFlags.PUBLIC.isSet(size.accessFlags) || sizeClass == null || !AccessFlags.PUBLIC.isSet(sizeClass.accessFlags) ||
        tall == null || wide == null
    ) {
        refuse("the tile $tile has no one public size it keeps its rows and columns in, found ${sizes.size}")
    }

    val reader = classDefByOrNull(SEARCH_DATE_READER) ?: refuse("the extension has no $SEARCH_DATE_READER")
    for ((name, shape) in TILE_STUBS) {
        val stub = reader.methods.singleOrNull {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.dateShape() == shape
        } ?: refuse("$SEARCH_DATE_READER has no static $name$shape")
        if (stub.implementation == null) refuse("$SEARCH_DATE_READER->$name has no code to fill")
    }

    return SearchTileSites(
        builder.definingClass, builder.name, builder.parameterTypes.map(CharSequence::toString), at,
        (code[at] as OneRegisterInstruction).registerA, tilesField, reads.map { it.toString() },
        tile, "$section->${place.name}($tile)$cell", cell, "$cell->${row.name}:I", "$cell->${column.name}:I",
        "$tile->${size.name}:${size.type}", "${sizeClass.type}->${tall.name}:I", "${sizeClass.type}->${wide.name}:I",
        "$section-><init>(${parts.joinToString("")})V", madeFrom,
    )
}

/**
 * Fills [SEARCH_DATE_READER]'s tile stub with the setter's own read of a tile's post, one kind of
 * tile after another, handed to the post stub [filterSearchDates] fills, its section stub with the
 * read of a section's tiles, its place stub with the read of a tile's place and size, and its cell
 * and section stubs with Instagram's making of a place and of a section like another, and has the
 * section builder hand the sections it answers to [KEEP_SECTIONS] and answer what that keeps
 * instead.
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
    fillStub(TILE_TAKEN_AT_STUB, TAKEN_AT_SHAPE, 2, "$kinds\nconst/4 v0, 0x0\nreturn-object v0")

    val section = sites.tiles.substringBefore("->")
    fillStub(
        SECTION_TILES_STUB, SECTION_TILES_SHAPE, 2,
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

    // The place's row and column, then the size's rows tall and columns wide, in a new int[4].
    fillStub(
        TILE_PLACE_STUB, TILE_PLACE_SHAPE, 6,
        """
            check-cast p0, $section
            check-cast p1, ${sites.tile}
            invoke-virtual { p0, p1 }, ${sites.place}
            move-result-object v0
            const/4 v3, 0x4
            new-array v1, v3, [I
            iget v2, v0, ${sites.row}
            const/4 v3, 0x0
            aput v2, v1, v3
            iget v2, v0, ${sites.column}
            const/4 v3, 0x1
            aput v2, v1, v3
            iget-object v0, p1, ${sites.size}
            iget v2, v0, ${sites.tall}
            const/4 v3, 0x2
            aput v2, v1, v3
            iget v2, v0, ${sites.wide}
            const/4 v3, 0x3
            aput v2, v1, v3
            return-object v1
        """,
    )

    fillStub(
        CELL_STUB, CELL_SHAPE, 3,
        """
            new-instance v0, ${sites.cell}
            invoke-direct { v0, p0, p1 }, ${sites.cell}-><init>(II)V
            return-object v0
        """,
    )

    // The constructor's parameters go in v1 up, the tiles, places and rows handed in and the rest
    // read off the section it's made like.
    val parts = sites.madeFrom.withIndex().joinToString("\n") { (index, part) ->
        when (part) {
            LIST -> "move-object v${index + 1}, p1"
            MAP -> "move-object v${index + 1}, p2"
            "I" -> "move v${index + 1}, p3"
            else -> "iget-object v${index + 1}, p0, $part"
        }
    }
    fillStub(
        SECTION_STUB, SECTION_SHAPE, sites.madeFrom.size + 5,
        """
            check-cast p0, $section
            new-instance v0, $section
            $parts
            invoke-direct/range { v0 .. v${sites.madeFrom.size} }, ${sites.made}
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
 * Swaps [SEARCH_DATE_READER]'s stub [name] of [shape] for a copy [registers] registers big (D8
 * compiles a stub's `return null` into its parameters alone) that runs [code] first.
 */
private fun BytecodePatchContext.fillStub(name: String, shape: String, registers: Int, code: String) {
    val methods = mutableClassDefBy(SEARCH_DATE_READER).methods
    val original = methods.single { it.name == name && it.dateShape() == shape }
    val stub = original.cloneMutable(additionalRegisters = (registers - original.implementation!!.registerCount).coerceAtLeast(0))
    methods.remove(original)
    methods.add(stub)
    stub.addInstructionsWithLabels(0, code)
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
 * its class and that item's one getter for its post, or from 458 one static call doing both off the
 * loop's iterator ([outlinedPostRead]), then the post's move into a register and its add to the
 * list. Answers the step's index, the post's class and the list's register.
 */
private fun BytecodePatchContext.copiedPost(code: List<Instruction>, at: Int): Triple<Int, String, Int>? {
    val (readAt, postType) = code.castPostRead(at) ?: outlinedPostRead(code, at) ?: return null
    val moved = code.getOrNull(readAt + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return null
    val post = (moved as OneRegisterInstruction).registerA
    val add = code.getOrNull(readAt + 2)?.takeIf { it.opcode in ADDS } ?: return null
    val added = add.calledMethod() ?: return null
    if (added.name != "add" || added.parameterTypes.map(CharSequence::toString) != listOf("Ljava/lang/Object;") || added.returnType != "Z") return null
    if ((add as FiveRegisterInstruction).registerCount != 2 || add.registerD != post) return null
    return Triple(at, postType, add.registerC)
}

/**
 * A cast of a register to an item's class at [at], then that item's getter for its post asked of
 * the register: the getter's index and the post's class.
 */
private fun List<Instruction>.castPostRead(at: Int): Pair<Int, String>? {
    val cast = getOrNull(at)?.takeIf { it.opcode == Opcode.CHECK_CAST } ?: return null
    val item = (cast as OneRegisterInstruction).registerA
    val itemType = ((cast as ReferenceInstruction).reference as TypeReference).type
    val getter = getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL } ?: return null
    val called = getter.calledMethod() ?: return null
    if (called.definingClass != itemType || called.parameterTypes.isNotEmpty() || !called.returnType.startsWith("L")) return null
    if ((getter as FiveRegisterInstruction).registerCount != 1 || getter.registerC != item) return null
    return at + 1 to called.returnType
}

/**
 * A static call at [at] taking the loop's iterator and answering a post, which Redex made of the
 * loops' own steps (LX/0I5c->A00 on 458's 386421780): its whole body is the iterator's next, the
 * cast to the item's class, that item's getter for its post and the post's return. Answers the
 * call's index and the post's class.
 */
private fun BytecodePatchContext.outlinedPostRead(code: List<Instruction>, at: Int): Pair<Int, String>? {
    val called = code.getOrNull(at)?.takeIf { it.opcode == Opcode.INVOKE_STATIC }?.calledMethod() ?: return null
    if (called.parameterTypes.map(CharSequence::toString) != listOf(ITERATOR) || !called.returnType.isModelClass()) return null
    val helper = classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.sameDateShape(called)
    } ?: return null
    val body = helper.implementation?.instructions?.toList() ?: return null
    if (body.size != 6) return null
    val next = body[0].takeIf { it.opcode == Opcode.INVOKE_INTERFACE }?.calledMethod() ?: return null
    if (next.definingClass != ITERATOR || next.name != "next" || body[1].opcode != Opcode.MOVE_RESULT_OBJECT) return null
    val (getterAt, post) = body.castPostRead(2) ?: return null
    if ((body[2] as OneRegisterInstruction).registerA != (body[1] as OneRegisterInstruction).registerA) return null
    val answer = body[getterAt + 1].takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return null
    if (body[5].opcode != Opcode.RETURN_OBJECT || (body[5] as OneRegisterInstruction).registerA != (answer as OneRegisterInstruction).registerA) return null
    return (at to post).takeIf { post == called.returnType }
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

/** A class of the app's own: not a Java, Android or Kotlin one, nor an array or a primitive. */
private fun String.isModelClass(): Boolean =
    startsWith("L") && !startsWith("Ljava/") && !startsWith("Landroid/") && !startsWith("Lkotlin/")

/** This class's public instance field [reference] names, of [type] when one is given, or null. */
private fun ClassDef.publicField(reference: FieldReference?, type: String? = null): Field? {
    if (reference == null || reference.definingClass != this.type) return null
    val field = fields.singleOrNull { it.name == reference.name && it.type == reference.type } ?: return null
    if (!AccessFlags.PUBLIC.isSet(field.accessFlags) || AccessFlags.STATIC.isSet(field.accessFlags)) return null
    return field.takeIf { type == null || it.type == type }
}

/**
 * For each of this constructor's parameters, the one field of [owner] it stores the parameter in
 * straight off its register, before anything writes that register, or null when there isn't one.
 */
private fun Method.storedParameters(owner: String): List<FieldReference?> {
    val parameters = parameterTypes.map(CharSequence::toString)
    val implementation = implementation ?: return parameters.map { null }
    val code = implementation.instructions.toList()
    val widths = parameters.map { if (it == "J" || it == "D") 2 else 1 }
    val self = implementation.registerCount - 1 - widths.sum()
    var register = self + 1
    return widths.map { width ->
        val parameter = register
        register += width
        val written = code.indexOfFirst { it.writesRegister(parameter) }.let { if (it < 0) code.size else it }
        code.take(written).filter { instruction ->
            instruction.opcode in STORES && (instruction as TwoRegisterInstruction).registerA == parameter && instruction.registerB == self
        }.map { (it as ReferenceInstruction).reference as FieldReference }
            .filter { it.definingClass == owner }
            .distinctBy { it.toString() }
            .singleOrNull()
    }
}

private fun Method.sameDateShape(other: MethodReference): Boolean =
    returnType == other.returnType && parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun Method.dateShape(): String = parameterTypes.joinToString("", "(", ")") + returnType
