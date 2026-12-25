/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.reels.lowviews.IG_PLAY_COUNT_FIELD
import app.morphe.patches.instagram.reels.lowviews.PLAY_COUNT_FIELD
import app.morphe.patches.instagram.reels.lowviews.VIEW_COUNT_FIELD
import app.morphe.patches.instagram.reels.origin.BUNDLE
import app.morphe.patches.instagram.reels.origin.USER_KEY
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val LOADED_ORDER_PATCH = "$REEL_SORT_PATCH, order of loaded posts"
internal const val LOADED_ORDER_STATUS = "profileLoadedOrder"
internal const val LOADED_POSTS = "$EXTENSION_PACKAGE/profile/LoadedPosts;"
internal const val POSTS_REBUILDING = "$LOADED_POSTS->postsRebuilding(Ljava/lang/Object;)V"
internal const val POSTS_LOADED = "$LOADED_POSTS->posts(Ljava/util/List;)Ljava/util/List;"
internal const val REELS_REBUILDING = "$LOADED_POSTS->reelsRebuilding(Ljava/lang/Object;)V"
internal const val REELS_LOADED = "$LOADED_POSTS->reels(Ljava/util/List;)Ljava/util/List;"
internal const val REELS_SORTED = "$LOADED_POSTS->reelsSorted(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"

/** The name of the Reels tab's sort asking for the most viewed reels, kept as its enum's name in Instagram's builds. */
internal const val MOST_VIEWS_SORT = "SORT_BY_MOST_VIEWS"

/** What the posts grid logs as it rebuilds its rows from the posts it has loaded, kept in Instagram's builds. */
internal const val POSTS_UPDATE = "ProfileGridItemTabAdapter.updateItemsWithProfileFeedObjects"

/** What a profile's Reels tab tells the grid it makes it is, and the extension tells that grid by. */
internal const val REELS_TAB_SOURCE = "profile_tab_clips"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"
private const val LONG = "Ljava/lang/Long;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val ITERATOR_NEXT = "Ljava/util/Iterator;->next()Ljava/lang/Object;"
private const val LIST_ITERATOR = "Ljava/util/List;->iterator()Ljava/util/Iterator;"

/** The Media fields the order reads: when it was posted, its counts, and who pinned it to a grid. */
internal const val TAKEN_AT_KEY = "taken_at"
internal const val LIKE_COUNT_KEY = "like_count"
internal const val COMMENT_COUNT_KEY = "comment_count"
internal const val GRID_PINS_KEY = "timeline_pinned_user_ids"
internal const val REEL_PINS_KEY = "clips_tab_pinned_user_ids"

/**
 * One grid's build of its rows: [method] of [owner] reads the items it has loaded from a List field at
 * [read] into [register], and each item is an [itemType].
 */
internal class LoadedGrid(val owner: String, val method: Method, val read: Int, val register: Int, val itemType: String)

/**
 * Where a profile's Reels tab switches its sort: [method], the tab's one static (tab, sort)V method,
 * with the tab's field holding its grid, [grid], and the one holding the key of the grid it shows, [key].
 */
internal class ReelsSortSwitch(val method: Method, val grid: Field, val key: Field)

/**
 * What the order hooks: the posts grid and its item's post field, the Reels grid, its item's reel field
 * and that reel's post field, the Reels tab's sort switch, and the Media getters the stubs call.
 */
internal class LoadedPostsSites(
    val posts: LoadedGrid,
    val postMedia: Field,
    val reels: LoadedGrid,
    val reelClip: Field,
    val clipMedia: Field,
    val getters: Map<String, Method>,
    val sortSwitch: ReelsSortSwitch,
)

private fun refuse(why: String): Nothing = throw PatchException("$LOADED_ORDER_PATCH: $why")

/**
 * Puts the order in when everything is found, and answers whether it went in. A build where either
 * grid moved logs why, and Sort reels on profiles goes in without it (#1096). A build where the full
 * screen viewer moved logs why, and the order goes in without the viewer keeping it (#1263).
 */
internal fun BytecodePatchContext.addLoadedOrder(): Boolean = try {
    val sites = findLoadedPosts()
    val viewer = reelsViewerOrNull()
    applyLoadedPosts(sites)
    viewer?.let { applyReelsViewer(it) }
    true
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_SORT_PATCH goes in without Order of loaded posts on profiles.")
    false
}

/**
 * Finds both grids' builds, the Reels tab's sort switch and the Media getters, and proves the
 * extension has its hooks and stubs, before anything changes.
 *
 * The posts grid is the one method logging [POSTS_UPDATE]: the first List it reads off a field after
 * that is the posts it has loaded, which it walks with each item cast to its item type, whose one
 * Media field is the post. The Reels grid is what a profile's Reels tab (the class whose onCreate reads
 * [USER_KEY]) makes handing it [REELS_TAB_SOURCE]. Its static (grid)List build reads one List field of
 * the grid and walks it at once, each item cast to its item type, which holds one reel whose class
 * holds one Media field. The tab switches its sort in [reelsSortSwitch], so Most viewed can show the
 * loaded reels by their own view counts (#1263). Nothing may jump to where a hook goes.
 */
internal fun BytecodePatchContext.findLoadedPosts(): LoadedPostsSites {
    val extension = classDefByOrNull(LOADED_POSTS) ?: refuse("the extension has no $LOADED_POSTS")
    for (hook in listOf(POSTS_REBUILDING, POSTS_LOADED, REELS_REBUILDING, REELS_LOADED, REELS_SORTED)) {
        if (extension.methods.none { it.signature() == hook && AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("the extension has no public static $hook")
        }
    }
    for ((stub, returns) in STUBS) {
        if (extension.methods.none { it.isStaticStub(stub, listOf(OBJECT), returns) }) refuse("the extension has no static $stub(Object)$returns to fill")
    }

    val posts = postsGrid()
    val postMedia = mediaField(posts.itemType) ?: refuse("the posts grid's item ${posts.itemType} doesn't hold one $MEDIA")
    val tab = reelsTabType()
    val reels = reelsBuild(reelsGridType(tab))
    val (reelClip, clipMedia) = reelPath(reels.itemType)
    val sortSwitch = reelsSortSwitch(tab, reels.owner)
    for (field in listOf(postMedia, reelClip, clipMedia)) {
        val owner = classDefByOrNull(field.definingClass) ?: refuse("this build has no ${field.definingClass}")
        if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(field.accessFlags)) {
            refuse("${field.definingClass}->${field.name} isn't a public field of a public class, so the extension can't read it")
        }
    }

    val getters = mapOf(
        "takenAt" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, TAKEN_AT_KEY, LONG),
        "likeCount" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, LIKE_COUNT_KEY, INTEGER),
        "commentCount" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, COMMENT_COUNT_KEY, INTEGER),
        "gridPins" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, GRID_PINS_KEY, LIST),
        "reelPins" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, REEL_PINS_KEY, LIST),
        "playCount" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, PLAY_COUNT_FIELD, INTEGER),
        "igPlayCount" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, IG_PLAY_COUNT_FIELD, INTEGER),
        "viewCount" to pandoGetter(LOADED_ORDER_PATCH, MEDIA, VIEW_COUNT_FIELD, INTEGER),
    )
    if (!AccessFlags.PUBLIC.isSet((classDefByOrNull(MEDIA) ?: refuse("this build has no $MEDIA")).accessFlags)) refuse("$MEDIA isn't public")
    getters.values.forEach { if (!AccessFlags.PUBLIC.isSet(it.accessFlags)) refuse("$MEDIA->${it.name} isn't public") }
    return LoadedPostsSites(posts, postMedia, reels, reelClip, clipMedia, getters, sortSwitch)
}

/** The stubs the patch fills, with what each answers. */
private val STUBS = listOf(
    "postMedia" to OBJECT, "reelMedia" to OBJECT, "takenAt" to LONG, "likeCount" to INTEGER,
    "commentCount" to INTEGER, "gridPins" to LIST, "reelPins" to LIST,
    "playCount" to INTEGER, "igPlayCount" to INTEGER, "viewCount" to INTEGER,
    "tabGridKey" to STRING, "clipMedia" to OBJECT,
)

/** The posts grid's rebuild: the one instance method logging [POSTS_UPDATE], with nothing to take. */
internal fun BytecodePatchContext.postsGrid(): LoadedGrid {
    val methods = classesLoadingString(POSTS_UPDATE).flatMap { it.methods }
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, POSTS_UPDATE) }
    val method = methods.singleOrNull() ?: refuse("expected one method logging $POSTS_UPDATE, found ${methods.size}")
    if (method.parameterTypes.isNotEmpty() || method.returnType != "V") refuse("${method.definingClass}->${method.name} isn't a ()V rebuild")
    val code = method.code()
    val logged = code.indices.firstOrNull { stringLoadedAt(code, it) == POSTS_UPDATE } ?: refuse("the posts grid doesn't load $POSTS_UPDATE itself")
    val read = (logged + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IGET_OBJECT && code[it].field()?.type == LIST }
        ?: refuse("the posts grid reads no List after logging its rebuild")
    val register = (code[read] as TwoRegisterInstruction).registerA
    val itemType = itemCast(code, read) ?: refuse("the posts grid doesn't walk a list casting each item")
    return checked(LoadedGrid(method.definingClass, method, read, register, itemType), "the posts grid")
}

/** A profile's Reels tab: the class whose onCreate(Bundle) reads [USER_KEY]. */
internal fun BytecodePatchContext.reelsTabType(): String {
    val creates = classesLoadingString(USER_KEY).flatMap { it.methods }.filter {
        it.name == "onCreate" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, USER_KEY)
    }
    val create = creates.singleOrNull() ?: refuse("expected one onCreate(Bundle) reading $USER_KEY, found ${creates.size}")
    return create.definingClass
}

/** The type of grid a profile's Reels tab, [tab] or the one [reelsTabType] finds, makes with [REELS_TAB_SOURCE]. */
internal fun BytecodePatchContext.reelsGridType(tab: String = reelsTabType()): String {
    val tabClass = classDefByOrNull(tab) ?: refuse("no Reels tab class")
    val made = tabClass.methods.flatMap { madeWith(it, REELS_TAB_SOURCE) }.distinct()
    return made.singleOrNull() ?: refuse("expected the Reels tab to make one grid with $REELS_TAB_SOURCE, found ${made.size}")
}

/**
 * Where the Reels tab [tab] switches its sort (#1263): its one static (tab, sort)V method, the sort
 * being the enum naming [MOST_VIEWS_SORT] (0CVY, with SORT_BY_LATEST and FILTER_BY_TRIALS, on 460),
 * which the tab calls as it comes up and when a sort is picked from the arrow (091H.A0C on 460). The
 * tab keeps its grid of type [grid] in one field, and the key of the grid it shows in the one String
 * field of its own the switch writes (091H.A0C, a random key per sort), which the full screen viewer
 * is told by. The hook goes in first thing, reading the grid field into the method's first local, so
 * the method needs one, its two parameters in reach of a 4-bit register, and nothing jumping to its
 * first instruction.
 */
internal fun BytecodePatchContext.reelsSortSwitch(tab: String, grid: String): ReelsSortSwitch {
    val sorts = classesLoadingString(MOST_VIEWS_SORT).filter { it.superclass == "Ljava/lang/Enum;" }.map { it.type }.distinct()
    val sort = sorts.singleOrNull() ?: refuse("expected one enum naming $MOST_VIEWS_SORT, found ${sorts.size}")
    val tabClass = classDefByOrNull(tab) ?: refuse("no Reels tab class")
    val switches = tabClass.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(tab, sort)
    }
    val switch = switches.singleOrNull() ?: refuse("expected the Reels tab to switch its sort in one static (tab, $sort)V method, found ${switches.size}")
    val fields = tabClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == grid }
    val field = fields.singleOrNull() ?: refuse("expected the Reels tab to keep its grid in one $grid field, found ${fields.size}")
    val registers = switch.implementation?.registerCount ?: refuse("the Reels tab's sort switch has no code")
    if (registers < 3 || registers - 1 > 15) refuse("the Reels tab's sort switch has no first local free or its parameters out of reach")
    if (0 in switch.jumpTargets()) refuse("a jump or exception handler enters the Reels tab's sort switch at its first instruction")
    val tabRegister = registers - 2
    val keys = switch.code().filter {
        it.opcode == Opcode.IPUT_OBJECT && (it as TwoRegisterInstruction).registerB == tabRegister &&
            it.field()?.let { key -> key.definingClass == tab && key.type == STRING } == true
    }.mapNotNull { it.field()?.name }.distinct()
    val keyName = keys.singleOrNull() ?: refuse("expected the Reels tab's sort switch to write one String field of the tab, found ${keys.size}")
    val key = tabClass.fields.singleOrNull { it.name == keyName && it.type == STRING && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuse("the Reels tab has no String field $keyName")
    if (!AccessFlags.PUBLIC.isSet(tabClass.accessFlags) || !AccessFlags.PUBLIC.isSet(key.accessFlags)) {
        refuse("$tab->$keyName isn't a public field of a public class, so the extension can't read it")
    }
    return ReelsSortSwitch(switch, field, key)
}

/** [grid]'s build of its rows: its one static (grid)List method reading one List of its own and walking it at once. */
internal fun BytecodePatchContext.reelsBuild(grid: String): LoadedGrid {
    val gridClass = classDefByOrNull(grid) ?: refuse("this build has no $grid")
    if (gridClass.fields.none { it.type == STRING && !AccessFlags.STATIC.isSet(it.accessFlags) }) {
        refuse("the Reels grid $grid keeps no text to tell a profile's Reels tab by")
    }
    val builds = gridClass.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == LIST && it.parameterTypes.map(Any::toString) == listOf(grid)
    }.mapNotNull { method ->
        val code = method.code()
        val reads = code.indices.filter { at ->
            val field = code[at].field()
            code[at].opcode == Opcode.IGET_OBJECT && field?.definingClass == grid && field.type == LIST &&
                code.getOrNull(at + 1)?.let { it.methodText() == LIST_ITERATOR && it.registersUsed().singleOrNull() == (code[at] as TwoRegisterInstruction).registerA } == true
        }
        val read = reads.singleOrNull() ?: return@mapNotNull null
        val itemType = itemCast(code, read) ?: return@mapNotNull null
        LoadedGrid(grid, method, read, (code[read] as TwoRegisterInstruction).registerA, itemType)
    }
    val build = builds.singleOrNull() ?: refuse("expected the Reels grid $grid to build its rows in one static method walking a list of its own, found ${builds.size}")
    return checked(build, "the Reels grid")
}

/** [grid] once nothing jumps to its first instruction or to right past its read, which is where the hooks go. */
private fun checked(grid: LoadedGrid, what: String): LoadedGrid {
    val targets = grid.method.jumpTargets()
    if (0 in targets) refuse("a jump or exception handler enters $what's build at its first instruction")
    if (grid.read + 1 in targets) refuse("something in $what jumps to just past its read of the loaded items")
    if (grid.read + 1 >= grid.method.code().size) refuse("$what ends at its read of the loaded items")
    return grid
}

/**
 * The type the first walk after [read] casts each item to: an Iterator's next(), its move-result-object,
 * then a check-cast of that register.
 */
private fun itemCast(code: List<Instruction>, read: Int): String? {
    for (at in read + 1 until code.size - 2) {
        if (code[at].methodText() != ITERATOR_NEXT || code[at + 1].opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val cast = code[at + 2]
        if (cast.opcode != Opcode.CHECK_CAST || (cast as OneRegisterInstruction).registerA != (code[at + 1] as OneRegisterInstruction).registerA) continue
        return ((cast as ReferenceInstruction).reference as TypeReference).type
    }
    return null
}

/** The types [method] makes with a constructor that's handed [string], read off where the string lands. */
private fun BytecodePatchContext.madeWith(method: Method, string: String): List<String> {
    val code = method.code()
    return code.indices.mapNotNull { at ->
        if (stringLoadedAt(code, at) != string) return@mapNotNull null
        val register = when (code[at].opcode) {
            Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> (code[at] as OneRegisterInstruction).registerA
            else -> (code.getOrNull(at + 1) as? OneRegisterInstruction)?.takeIf { code[at + 1].opcode == Opcode.MOVE_RESULT_OBJECT }?.registerA
        } ?: return@mapNotNull null
        (at + 1 until code.size).firstOrNull { next ->
            val call = (code[next] as? ReferenceInstruction)?.reference as? MethodReference
            (code[next].opcode == Opcode.INVOKE_DIRECT || code[next].opcode == Opcode.INVOKE_DIRECT_RANGE) && call?.name == "<init>" &&
                register in code[next].registersUsed()
        }?.let { ((code[it] as ReferenceInstruction).reference as MethodReference).definingClass }
    }
}

/** The one instance field of [type] holding a [MEDIA], or null. */
private fun BytecodePatchContext.mediaField(type: String): Field? =
    classDefByOrNull(type)?.fields?.filter { it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags) }?.singleOrNull()

/** The Reels item's one field whose class holds one [MEDIA], and that field. */
private fun BytecodePatchContext.reelPath(item: String): Pair<Field, Field> {
    val itemClass = classDefByOrNull(item) ?: refuse("this build has no Reels item $item")
    val paths = itemClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type.startsWith("L") }
        .mapNotNull { field -> mediaField(field.type)?.let { field to it } }
    return paths.singleOrNull() ?: refuse("expected the Reels item $item to hold one reel holding a $MEDIA, found ${paths.size}")
}

/**
 * Only called once [findLoadedPosts] found everything. Each grid hands itself to the extension first
 * thing in its build and its loaded items right after reading them, taking back the list it builds its
 * rows from. The stubs read an item's post and a post's time, counts and pins.
 */
internal fun BytecodePatchContext.applyLoadedPosts(sites: LoadedPostsSites) {
    for ((grid, rebuilding, loaded) in listOf(
        Triple(sites.posts, POSTS_REBUILDING, POSTS_LOADED),
        Triple(sites.reels, REELS_REBUILDING, REELS_LOADED),
    )) {
        val method = mutableClassDefBy(grid.owner).methods.single {
            it.name == grid.method.name && it.parameterTypes.map(Any::toString) == grid.method.parameterTypes.map(Any::toString) &&
                it.returnType == grid.method.returnType
        }
        val v = grid.register
        method.addInstructions(
            grid.read + 1,
            """
                invoke-static/range { v$v .. v$v }, $loaded
                move-result-object v$v
            """,
        )
        method.addInstructions(0, "invoke-static/range { p0 .. p0 }, $rebuilding")
    }

    val switch = sites.sortSwitch
    val grid = switch.grid
    mutableClassDefBy(switch.method.definingClass).methods.single {
        it.name == switch.method.name && it.parameterTypes.map(Any::toString) == switch.method.parameterTypes.map(Any::toString) &&
            it.returnType == switch.method.returnType
    }.addInstructions(
        0,
        """
            iget-object v0, p0, ${grid.definingClass}->${grid.name}:${grid.type}
            invoke-static { v0, p0, p1 }, $REELS_SORTED
        """,
    )
    val key = switch.key
    fillStub(
        LOADED_POSTS, "tabGridKey", STRING, 2,
        """
            instance-of v0, p0, ${key.definingClass}
            if-eqz v0, :none
            check-cast p0, ${key.definingClass}
            iget-object p0, p0, ${key.definingClass}->${key.name}:$STRING
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )

    val post = sites.postMedia
    fillStub(
        LOADED_POSTS, "postMedia", OBJECT, 2,
        """
            instance-of v0, p0, ${post.definingClass}
            if-eqz v0, :none
            check-cast p0, ${post.definingClass}
            iget-object p0, p0, ${post.definingClass}->${post.name}:${post.type}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    val clip = sites.reelClip
    val media = sites.clipMedia
    fillStub(
        LOADED_POSTS, "clipMedia", OBJECT, 2,
        """
            instance-of v0, p0, ${media.definingClass}
            if-eqz v0, :none
            check-cast p0, ${media.definingClass}
            iget-object p0, p0, ${media.definingClass}->${media.name}:${media.type}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    fillStub(
        LOADED_POSTS, "reelMedia", OBJECT, 2,
        """
            instance-of v0, p0, ${clip.definingClass}
            if-eqz v0, :none
            check-cast p0, ${clip.definingClass}
            iget-object p0, p0, ${clip.definingClass}->${clip.name}:${clip.type}
            if-eqz p0, :none
            iget-object p0, p0, ${media.definingClass}->${media.name}:${media.type}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    for ((stub, getter) in sites.getters) {
        fillStub(
            LOADED_POSTS, stub, getter.returnType, 1,
            """
                check-cast p0, $MEDIA
                invoke-virtual { p0 }, $MEDIA->${getter.name}()${getter.returnType}
                move-result-object p0
                return-object p0
            """,
        )
    }
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Method.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.methodText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
    "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
}

private fun Instruction.registersUsed(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}
