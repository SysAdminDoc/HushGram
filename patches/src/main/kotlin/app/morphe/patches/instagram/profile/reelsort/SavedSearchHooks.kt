/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.direct.lock.SAVED_COLLECTION_TYPE
import app.morphe.patches.instagram.direct.lock.SAVED_POSTS_FEED
import app.morphe.patches.instagram.direct.lock.SAVED_REELS_FETCHER
import app.morphe.patches.instagram.direct.lock.findCollectionReader
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.authorBridges
import app.morphe.patches.instagram.download.captionBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val SAVED_SEARCH_PATCH = "$REEL_SORT_PATCH, search in Saved"
internal const val SAVED_SEARCH_STATUS = "savedLoadedSearch"
internal const val SAVED_SEARCH = "$EXTENSION_PACKAGE/profile/SavedSearch;"
internal const val SAVED_POSTS = "$SAVED_SEARCH->posts(Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;"
internal const val SAVED_PAGE = "$SAVED_SEARCH->page(Ljava/lang/Object;I)V"
internal const val SAVED_MAY_LOAD = "$SAVED_SEARCH->mayLoadMore(Ljava/lang/Object;I)I"
internal const val SAVED_OFFER = "$SAVED_SEARCH->offer(Ljava/lang/Object;Landroid/content/Context;Ljava/lang/Object;)V"

/** The name the options sheet of Saved and of a collection is built under, kept in Instagram's builds. */
internal const val SAVED_OPTIONS_SHEET = "SavedCollectionOptionsActionSheet"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"
private const val VIEW = "Landroid/view/View;"
private const val CONTEXT = "Landroid/content/Context;"
private const val CLICK = "Landroid/view/View\$OnClickListener;"
private const val ITERATOR_NEXT = "Ljava/util/Iterator;->next()Ljava/lang/Object;"
private const val LIST_ADD = "Ljava/util/List;->add(Ljava/lang/Object;)Z"

/** The stubs the patch fills, with their parameters and what each answers. */
internal val SAVED_STUBS = listOf(
    Triple("postOf", listOf(OBJECT), OBJECT),
    Triple("collectionOf", listOf(OBJECT), OBJECT),
    Triple("collectionId", listOf(OBJECT), STRING),
    Triple("collectionName", listOf(OBJECT), STRING),
    Triple("sheetCollection", listOf(OBJECT), OBJECT),
    Triple("addSheetRow", listOf(OBJECT, STRING, CLICK), "V"),
    Triple("rebuildPosts", listOf(OBJECT, LIST), "V"),
)

/**
 * What Search in Saved hooks and reads (#1098). [grid] is the screen of All and of one collection,
 * [rows] its row maker taking each page of loaded items, [page] its handler of a page, which clears
 * the grid first on a first page, and [fetch] its fetch, whose first flag asks for a first page.
 * Each [item] holds its post through [itemPost], a getter or a field. [options] is where the options
 * sheet of a collection is about to read its rows, with the sheet in [sheet], the sheet's context in
 * [context] and the options in [self].
 */
internal class SavedSearchSites(
    val grid: String,
    val gridCollection: FieldReference,
    val rows: Method,
    val item: String,
    val itemPost: Any,
    val page: Method,
    val pageList: FieldReference,
    val fetch: Method,
    val reelsScreen: String?,
    val reelsCollection: FieldReference?,
    val options: Method,
    val optionsAt: Int,
    val sheet: Int,
    val context: Int,
    val self: Int,
    val adder: MethodReference,
    val optionsHolder: FieldReference,
    val optionsCollection: MethodReference,
    val collectionId: FieldReference,
    val collectionName: FieldReference,
)

private fun refuse(why: String): Nothing = throw PatchException("$SAVED_SEARCH_PATCH: $why")

/**
 * The search in Saved, ready to go in, or null after the patch log says why it can't. It reads a
 * post's caption and, when this build lets it, who posted it.
 */
internal fun BytecodePatchContext.savedSearch(): (() -> Unit)? = try {
    val sites = findSavedSearch()
    val caption = captionBridges(SAVED_SEARCH_PATCH, "$REEL_SORT_PATCH goes in without Search in Saved")
        ?: refuse("can't read a post's caption in this Instagram build")
    val author = authorBridges(SAVED_SEARCH_PATCH, "Search in Saved goes in without @usernames")
    val write: () -> Unit = {
        applySavedSearch(sites)
        caption()
        author?.invoke()
    }
    write
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. $REEL_SORT_PATCH goes in without Search in Saved.")
    null
}

/**
 * Finds everything before anything changes, and proves the extension has its hooks and stubs.
 *
 * The grid is the one class loading [SAVED_POSTS_FEED] with one SavedCollection field and one row
 * maker: an instance (List)List method casting each item it walks and handing the item's post to a
 * method of its own. Its page handler is its one static (page, grid, Z, Z, Z)V method, which reads
 * the page's List first, and its fetch its one static (grid, Z, Z, Z)V method: every next page of
 * the grid, Instagram's own fill of a short grid among them, goes through it with its first flag
 * off. The options sheet is made in the one (View)V method loading [SAVED_OPTIONS_SHEET].
 */
internal fun BytecodePatchContext.findSavedSearch(): SavedSearchSites {
    val extension = classDefByOrNull(SAVED_SEARCH) ?: refuse("the extension has no $SAVED_SEARCH")
    for (hook in listOf(SAVED_POSTS, SAVED_PAGE, SAVED_MAY_LOAD, SAVED_OFFER)) {
        if (extension.methods.none { it.signature() == hook && AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("the extension has no public static $hook")
        }
    }
    for ((stub, parameters, returns) in SAVED_STUBS) {
        if (extension.methods.none { it.isStaticStub(stub, parameters, returns) }) refuse("the extension has no static $stub to fill")
    }

    val grids = classesLoadingString(SAVED_POSTS_FEED).mapNotNull { owner ->
        val field = owner.fields.filter { it.type == SAVED_COLLECTION_TYPE && !AccessFlags.STATIC.isSet(it.accessFlags) }.singleOrNull()
            ?: return@mapNotNull null
        owner.methods.filter { rowMaker(owner.type, it) != null }.singleOrNull()?.let { Triple(owner, field, it) }
    }
    val (grid, field, rows) = grids.singleOrNull() ?: refuse("expected one Saved grid making a row of each post, found ${grids.size}")
    val (item, itemPost) = rowMaker(grid.type, rows)!!
    if (0 in rows.jumpTargets()) refuse("something jumps back to the start of the Saved grid's row maker")

    val pages = grid.methods.filter {
        val parameters = it.parameterTypes.map(Any::toString)
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && parameters.size == 5 && parameters[0].startsWith("L") &&
            parameters[1] == grid.type && parameters.drop(2).all { flag -> flag == "Z" }
    }
    val page = pages.singleOrNull() ?: refuse("expected the Saved grid to take its pages in one static method, found ${pages.size}")
    val first = page.code().firstOrNull()
    val pageList = first?.fieldRef()?.takeIf {
        first.opcode == Opcode.IGET_OBJECT && it.type == LIST && it.definingClass == page.parameterTypes[0].toString()
    } ?: refuse("the Saved grid doesn't read its page's posts first")
    if (0 in page.jumpTargets()) refuse("something jumps back to the start of the Saved grid's page handler")

    val fetches = grid.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(grid.type, "Z", "Z", "Z")
    }
    val fetch = fetches.singleOrNull() ?: refuse("expected the Saved grid to fetch in one static method, found ${fetches.size}")
    val locals = fetch.implementation?.let { it.registerCount - 4 } ?: refuse("the Saved grid's fetch has no body")
    if (locals < 1) refuse("the Saved grid's fetch has no local register to borrow")
    if (0 in fetch.jumpTargets()) refuse("something jumps back to the start of the Saved grid's fetch")

    val reels = classesLoadingString(SAVED_REELS_FETCHER).mapNotNull { owner ->
        owner.fields.filter { it.type == SAVED_COLLECTION_TYPE && !AccessFlags.STATIC.isSet(it.accessFlags) }.singleOrNull()?.let { owner to it }
    }
    val reelsScreen = reels.singleOrNull()
    if (reelsScreen == null) patchLog.info("$SAVED_SEARCH_PATCH: expected one Saved Reels screen, found ${reels.size}. Saved's Reels aren't searched.")

    val options = optionsSheet()
    val reader = try {
        findCollectionReader()
    } catch (unknown: PatchException) {
        refuse(unknown.message ?: "a collection's id didn't match")
    }

    val pageClass = classDefByOrNull(pageList.definingClass) ?: refuse("this build has no ${pageList.definingClass}")
    val pageField = pageClass.fields.singleOrNull { it.name == pageList.name && it.type == LIST } ?: refuse("${pageClass.type} has no ${pageList.name}")
    if (pageClass.methods.none { it.name == "<init>" && it.parameterTypes.isEmpty() && AccessFlags.PUBLIC.isSet(it.accessFlags) }) {
        refuse("the Saved grid's page can't be made from outside")
    }
    if (AccessFlags.FINAL.isSet(pageField.accessFlags)) refuse("the Saved grid's page keeps its posts in a final field")
    open(pageClass, pageField.accessFlags, "the Saved grid's page")
    open(grid, page.accessFlags, "the Saved grid's page handler")
    open(grid, field.accessFlags, "the Saved grid's collection")
    reelsScreen?.let { (screen, collection) -> open(screen, collection.accessFlags, "the Saved Reels screen's collection") }
    val itemClass = classDefByOrNull(item) ?: refuse("this build has no $item")
    val postFlags = when (itemPost) {
        is MethodReference -> itemClass.methods.singleOrNull { it.name == itemPost.name && it.parameterTypes.isEmpty() && it.returnType == itemPost.returnType }?.accessFlags
        is FieldReference -> itemClass.fields.singleOrNull { it.name == itemPost.name && it.type == itemPost.type }?.accessFlags
        else -> null
    } ?: refuse("$item doesn't declare its post itself")
    open(itemClass, postFlags, "the Saved grid's item's post")
    open(classDefByOrNull(SAVED_COLLECTION_TYPE) ?: refuse("this build has no $SAVED_COLLECTION_TYPE"), AccessFlags.PUBLIC.value, "a collection")

    return SavedSearchSites(
        grid.type, field.asReference(), rows, item, itemPost, page, pageList, fetch,
        reelsScreen?.first?.type, reelsScreen?.second?.asReference(),
        options.method, options.at, options.sheet, options.context, options.self, options.adder,
        options.holder, options.collection, reader.id, reader.name,
    )
}

/**
 * [method] as the grid's row maker, with its item type and the item's post (a getter or a field), or
 * null. The post read comes right after the cast of each item the walk gets.
 */
private fun BytecodePatchContext.rowMaker(grid: String, method: Method): Pair<String, Any>? {
    if (AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != LIST || method.parameterTypes.map(Any::toString) != listOf(LIST)) return null
    val code = method.code()
    val makesRow = code.any {
        val call = it.methodRef()
        it.opcode == Opcode.INVOKE_DIRECT && call?.definingClass == grid && call.parameterTypes.map(Any::toString) == listOf(MEDIA)
    }
    if (!makesRow) return null
    for (at in 0 until code.size - 3) {
        if (code[at].methodText() != ITERATOR_NEXT || code[at + 1].opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val cast = code[at + 2]
        if (cast.opcode != Opcode.CHECK_CAST) continue
        val item = ((cast as ReferenceInstruction).reference as TypeReference).type
        val read = code[at + 3]
        val call = read.methodRef()
        val field = read.fieldRef()
        return when {
            read.opcode == Opcode.INVOKE_VIRTUAL && call != null && call.definingClass == item && call.returnType == MEDIA && call.parameterTypes.isEmpty() -> item to call
            read.opcode == Opcode.IGET_OBJECT && field != null && field.definingClass == item && field.type == MEDIA -> item to field
            else -> null
        }
    }
    return null
}

private class OptionsSheet(
    val method: Method,
    val at: Int,
    val sheet: Int,
    val context: Int,
    val self: Int,
    val adder: MethodReference,
    val holder: FieldReference,
    val collection: MethodReference,
)

/**
 * The options sheet: in the one (View)V method loading [SAVED_OPTIONS_SHEET], the sheet is the new
 * object made with the name and a Context, and the hook goes where the code first asks the sheet
 * for its rows, once every row of Instagram's is in. Nothing writes the sheet, the context or the
 * options between. The sheet's plain row adder is its one public (String, OnClickListener)V method
 * adding a row to a List itself, and the collection is what the options' one interface field
 * answers through its ()SavedCollection method.
 */
private fun BytecodePatchContext.optionsSheet(): OptionsSheet {
    val methods = classesLoadingString(SAVED_OPTIONS_SHEET).flatMap { it.methods }.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(VIEW) &&
            loadsString(it, SAVED_OPTIONS_SHEET)
    }
    val method = methods.singleOrNull() ?: refuse("expected one method making Saved's options sheet, found ${methods.size}")
    val code = method.code()
    val named = code.indices.firstOrNull { stringLoadedAt(code, it) == SAVED_OPTIONS_SHEET } ?: refuse("the options sheet doesn't load its name")
    val name = when (code[named].opcode) {
        Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> (code[named] as OneRegisterInstruction).registerA
        else -> (code.getOrNull(named + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction)?.registerA
    } ?: refuse("the options sheet drops its name")
    val made = (named + 1 until code.size).firstOrNull { at ->
        code[at].opcode == Opcode.INVOKE_DIRECT && code[at].methodRef()?.name == "<init>" && name in code[at].registersUsed()
    } ?: refuse("the options sheet isn't made with its name")
    val init = code[made].methodRef()!!
    val arguments = code[made].registersUsed()
    if (init.parameterTypes.firstOrNull()?.toString() != CONTEXT) refuse("the options sheet isn't made with a Context")
    val sheet = arguments[0]
    val context = arguments[1]
    val type = init.definingClass
    val at = (made + 1 until code.size).firstOrNull { index ->
        val call = code[index].methodRef()
        code[index].opcode == Opcode.INVOKE_VIRTUAL && call?.definingClass == type && call.parameterTypes.isEmpty() && call.returnType == LIST &&
            code[index].registersUsed().firstOrNull() == sheet
    } ?: refuse("the options sheet is never asked for its rows")
    val self = method.implementation!!.registerCount - 2
    if ((made + 1 until at).any { code[it].writes(sheet) || code[it].writes(context) } || code.any { it.writes(self) }) {
        refuse("the options sheet's maker writes over the sheet, its context or itself")
    }
    if (sheet > 15 || context > 15 || self > 15) refuse("the options sheet's maker keeps the sheet, its context or itself past v15")

    val sheetClass = classDefByOrNull(type) ?: refuse("this build has no $type")
    val adders = sheetClass.methods.filter { adder ->
        !AccessFlags.STATIC.isSet(adder.accessFlags) && AccessFlags.PUBLIC.isSet(adder.accessFlags) && adder.returnType == "V" &&
            adder.parameterTypes.map(Any::toString) == listOf(STRING, CLICK) && adder.code().any { it.methodText() == LIST_ADD }
    }
    val adder = adders.singleOrNull() ?: refuse("expected the options sheet to add a plain row in one method, found ${adders.size}")
    open(sheetClass, adder.accessFlags, "the options sheet's row adder")

    val owner = classDefByOrNull(method.definingClass)!!
    val reads = owner.methods.flatMap { each ->
        val body = each.code()
        body.indices.mapNotNull { index ->
            val call = body[index].methodRef() ?: return@mapNotNull null
            if (body[index].opcode != Opcode.INVOKE_INTERFACE || call.returnType != SAVED_COLLECTION_TYPE || call.parameterTypes.isNotEmpty()) return@mapNotNull null
            val receiver = body[index].registersUsed().first()
            val read = (index - 1 downTo 0).firstOrNull { body[it].writes(receiver) }?.let { body[it] } ?: return@mapNotNull null
            val field = read.fieldRef()?.takeIf { read.opcode == Opcode.IGET_OBJECT && it.definingClass == owner.type && it.type == call.definingClass }
                ?: return@mapNotNull null
            field to call
        }
    }.distinctBy { (field, call) -> "${field.name} ${call.name}" }
    val (holder, collection) = reads.singleOrNull() ?: refuse("expected the options to read their collection one way, found ${reads.size}")
    open(owner, owner.fields.single { it.name == holder.name && it.type == holder.type }.accessFlags, "the options' collection")
    return OptionsSheet(method, at, sheet, context, self, adder.asReference(), holder, collection)
}

/** Refuses unless [owner] and a member of it with [flags] can be reached from the extension. */
private fun open(owner: ClassDef, flags: Int, what: String) {
    if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(flags)) refuse("$what isn't public, so the extension can't reach it")
}

/**
 * Only called once [findSavedSearch] found everything. The row maker hands each page to the
 * extension first, taking back the posts to make rows of. The page handler tells it a first page is
 * coming, the fetch asks it first, with its first flag, and returns when it answers 0, and the
 * options sheet offers the search's row once Instagram's rows are in. The stubs read an item's
 * post, a screen's collection and that collection's id and name, add a plain row to the sheet, and
 * rebuild the grid from a page made of the posts it has loaded, through its own page handler.
 */
internal fun BytecodePatchContext.applySavedSearch(sites: SavedSearchSites) {
    mutableOf(sites.rows).addInstructions(
        0,
        """
            invoke-static/range { p0 .. p1 }, $SAVED_POSTS
            move-result-object p1
        """,
    )
    mutableOf(sites.page).addInstructions(0, "invoke-static/range { p1 .. p2 }, $SAVED_PAGE")
    val fetch = mutableOf(sites.fetch)
    fetch.requireLocals(SAVED_SEARCH_PATCH, 1)
    fetch.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p1 }, $SAVED_MAY_LOAD
            move-result v0
            if-nez v0, :load
            return-void
        """,
        ExternalLabel("load", fetch.getInstruction(0)),
    )
    mutableOf(sites.options).addInstructionsAtControlFlowLabel(
        sites.optionsAt,
        "invoke-static { v${sites.sheet}, v${sites.context}, v${sites.self} }, $SAVED_OFFER",
    )

    val read = when (val post = sites.itemPost) {
        is MethodReference -> "invoke-virtual { p0 }, ${post.text()}\n move-result-object p0"
        is FieldReference -> "iget-object p0, p0, ${post.text()}"
        else -> refuse("no way to read the item's post")
    }
    fillStub(
        SAVED_SEARCH, "postOf", OBJECT, 2,
        """
            instance-of v0, p0, ${sites.item}
            if-eqz v0, :none
            check-cast p0, ${sites.item}
            $read
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    val reels = if (sites.reelsScreen != null && sites.reelsCollection != null) {
        """
            instance-of v0, p0, ${sites.reelsScreen}
            if-eqz v0, :none
            check-cast p0, ${sites.reelsScreen}
            iget-object p0, p0, ${sites.reelsCollection.text()}
            return-object p0
        """
    } else {
        ""
    }
    fillStub(
        SAVED_SEARCH, "collectionOf", OBJECT, 2,
        """
            instance-of v0, p0, ${sites.grid}
            if-eqz v0, :reels
            check-cast p0, ${sites.grid}
            iget-object p0, p0, ${sites.gridCollection.text()}
            return-object p0
            :reels
            $reels
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    for ((stub, field) in listOf("collectionId" to sites.collectionId, "collectionName" to sites.collectionName)) {
        fillStub(
            SAVED_SEARCH, stub, STRING, 1,
            """
                check-cast p0, $SAVED_COLLECTION_TYPE
                iget-object p0, p0, ${field.text()}
                return-object p0
            """,
        )
    }
    // Answers an Object: the options sheet's collection, or null when it has no options, so both ways out may meet at one return.
    fillStub(
        SAVED_SEARCH, "sheetCollection", OBJECT, 1,
        """
            check-cast p0, ${sites.optionsHolder.definingClass}
            iget-object p0, p0, ${sites.optionsHolder.text()}
            if-eqz p0, :none
            invoke-interface { p0 }, ${sites.optionsCollection.text()}
            move-result-object p0
            :none
            return-object p0
        """,
    )
    fillStub(
        SAVED_SEARCH, "addSheetRow", "V", 3,
        """
            check-cast p0, ${sites.adder.definingClass}
            invoke-virtual { p0, p1, p2 }, ${sites.adder.text()}
            return-void
        """,
        listOf(OBJECT, STRING, CLICK),
    )
    val page = sites.pageList.definingClass
    fillStub(
        SAVED_SEARCH, "rebuildPosts", "V", 5,
        """
            check-cast p0, ${sites.grid}
            new-instance v0, $page
            invoke-direct { v0 }, $page-><init>()V
            iput-object p1, v0, ${sites.pageList.text()}
            const/4 v1, 0x1
            const/4 v2, 0x0
            invoke-static { v0, p0, v1, v2, v2 }, ${sites.page.signature()}
            return-void
        """,
        listOf(OBJECT, LIST),
    )
}

private fun BytecodePatchContext.mutableOf(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Method.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Method.asReference(): MethodReference = com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
    definingClass, name, parameterTypes.map(Any::toString), returnType,
)

private fun com.android.tools.smali.dexlib2.iface.Field.asReference(): FieldReference =
    com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(definingClass, name, type)

private fun MethodReference.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.text() = "$definingClass->$name:$type"

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.methodText(): String? = methodRef()?.text()

private fun Instruction.registersUsed(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

/** Whether this instruction writes [register], a wide write's second half included. */
private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}
