/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesReadingObjects
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.reels.partnership.ReelsPageSites
import app.morphe.patches.instagram.reels.partnership.fillReelsItemMedia
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.filterReelsPage
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.patches.instagram.reels.live.ReelsItemInserts
import app.morphe.patches.instagram.reels.live.filterReelsItemInserts
import app.morphe.util.isA
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

private const val PATCH = "Clean up Reels"

internal const val FRIEND_LANE_PICKS = "$EXTENSION_PACKAGE/reels/FriendLanePicks;"
internal const val FRIEND_PICKS_FILTER = "$FRIEND_LANE_PICKS->page(Ljava/util/List;Ljava/lang/String;)Ljava/util/List;"

/** Takes the reel a pick-less page kept back off the Friends tab once its viewer holds others (#503). */
internal const val FRIEND_PICKS_ADDED = "$FRIEND_LANE_PICKS->added(Ljava/util/List;Ljava/lang/String;I)Ljava/util/List;"

/** What a post says about friends and it, the public interface over Instagram's two models of it. */
internal const val SOCIAL_CONTEXT_INFO = "Lcom/instagram/api/schemas/SocialContextInfoIntf;"

/** The Media fields naming friends on a post, and the JSON key of a social context's faces. */
internal const val SOCIAL_CONTEXT_FIELD = "social_context"
internal const val TOP_LIKERS_FIELD = "top_likers"
internal const val FACEPILE_KEY = "social_context_facepile_users"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

/** The bodies of the extension's stubs that read the friends named on a post. */
internal class FriendPicksReads(
    val socialContexts: String,
    val faces: String,
    val sourceUser: String,
    val topLikers: String,
    val username: String,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Checks the extension has the page filter and its stubs, then finds how a post's friends are read:
 * Media's social context and top likers and User's username by the hash of their field, and on the
 * social context, whose faces are filled in ahead of time so its getter holds no hash, the source
 * user as the one getter answering a user and the faces as the list getter its writer calls right
 * before writing their key. Fails before anything changes when any of it can't be told.
 */
internal fun BytecodePatchContext.findFriendPicks(): FriendPicksReads {
    val extension = classDefByOrNull(FRIEND_LANE_PICKS) ?: refuse("the extension has no $FRIEND_LANE_PICKS")
    if (extension.methods.none { it.isStaticStub("page", listOf(LIST, STRING), LIST) }) {
        refuse("the extension has no static page(List, String)List")
    }
    listOf(
        "media" to OBJECT, "socialContexts" to LIST, "faces" to LIST, "sourceUser" to OBJECT,
        "topLikers" to LIST, "username" to STRING,
    )
        .filter { (stub, returns) -> extension.methods.none { it.isStaticStub(stub, listOf(OBJECT), returns) } }
        .forEach { (stub, returns) -> refuse("the extension has no static $stub(Object)$returns to fill") }

    val contexts = pandoGetter(PATCH, MEDIA, SOCIAL_CONTEXT_FIELD, LIST)
    val likers = pandoGetter(PATCH, MEDIA, TOP_LIKERS_FIELD, LIST)
    val username = pandoGetter(PATCH, USER, "username", STRING)
    listOf(contexts, likers, username).forEach { getter ->
        if (!AccessFlags.PUBLIC.isSet(getter.accessFlags)) refuse("${getter.definingClass}->${getter.name} isn't public")
    }
    for (type in listOf(MEDIA, USER)) {
        if (!AccessFlags.PUBLIC.isSet((classDefByOrNull(type) ?: refuse("$type isn't in this build")).accessFlags)) {
            refuse("$type isn't public, so the extension can't reach it")
        }
    }

    val info = classDefByOrNull(SOCIAL_CONTEXT_INFO) ?: refuse("$SOCIAL_CONTEXT_INFO isn't in this build")
    if (!AccessFlags.INTERFACE.isSet(info.accessFlags) || !AccessFlags.PUBLIC.isSet(info.accessFlags)) {
        refuse("$SOCIAL_CONTEXT_INFO is no longer a public interface")
    }
    val sources = info.methods.filter { it.parameterTypes.isEmpty() && it.returnType == USER }
    val source = sources.singleOrNull()
        ?: refuse("expected one getter on $SOCIAL_CONTEXT_INFO answering a user, found ${sources.size}")
    val faces = facesGetter()

    return FriendPicksReads(
        socialContexts = virtualBody(MEDIA, contexts.name, LIST),
        faces = interfaceBody(faces, LIST),
        sourceUser = interfaceBody(source.name, USER),
        topLikers = virtualBody(MEDIA, likers.name, LIST),
        username = virtualBody(USER, username.name, STRING),
    )
}

/** The social context's getter for its faces: the last list getter its writer calls before their key. */
private fun BytecodePatchContext.facesGetter(): String {
    // 457's JSON writer takes the interface too, and reads the faces after their key, so it's the map writer.
    val writers = classesLoadingString(FACEPILE_KEY).flatMap { it.methods }.filter { method ->
        method.parameterTypes.any { it.toString() == SOCIAL_CONTEXT_INFO } && method.returnType == "Ljava/util/Map;" &&
            loadsString(method, FACEPILE_KEY)
    }
    val writer = writers.singleOrNull()
        ?: refuse("expected one method writing a $SOCIAL_CONTEXT_INFO with $FACEPILE_KEY, found ${writers.size}")
    return facesCalledIn(writer)
}

private fun BytecodePatchContext.facesCalledIn(writer: Method): String {
    val code = writer.implementation?.instructions?.toList().orEmpty()
    val key = code.indices.firstOrNull { stringLoadedAt(code, it) == FACEPILE_KEY }
        ?: refuse("${writer.definingClass}->${writer.name} doesn't load $FACEPILE_KEY where it can be read")
    val call = (key - 1 downTo 0).asSequence().mapNotNull { at ->
        val instruction = code[at]
        val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        called?.takeIf {
            instruction.opcode == Opcode.INVOKE_INTERFACE && it.definingClass == SOCIAL_CONTEXT_INFO &&
                it.parameterTypes.isEmpty() && it.returnType == LIST
        }
    }.firstOrNull() ?: refuse("${writer.definingClass}->${writer.name} calls no list getter before $FACEPILE_KEY")
    return call.name
}

/** A stub's body that hands its argument, a [type], to its getter [name] and answers what it reads. */
private fun virtualBody(type: String, name: String, returns: String) = """
    check-cast p0, $type
    invoke-virtual { p0 }, $type->$name()$returns
    move-result-object p0
    return-object p0
"""

/** The same through [SOCIAL_CONTEXT_INFO]. */
private fun interfaceBody(name: String, returns: String) = """
    check-cast p0, $SOCIAL_CONTEXT_INFO
    invoke-interface { p0 }, $SOCIAL_CONTEXT_INFO->$name()$returns
    move-result-object p0
    return-object p0
"""

/** Fills the stubs that read the friends named on a post. */
internal fun BytecodePatchContext.fillFriendPicks(page: ReelsPageSites, reads: FriendPicksReads) {
    fillReelsItemMedia(FRIEND_LANE_PICKS, page)
    fillStub(FRIEND_LANE_PICKS, "socialContexts", LIST, 1, reads.socialContexts)
    fillStub(FRIEND_LANE_PICKS, "faces", LIST, 1, reads.faces)
    fillStub(FRIEND_LANE_PICKS, "sourceUser", OBJECT, 1, reads.sourceUser)
    fillStub(FRIEND_LANE_PICKS, "topLikers", LIST, 1, reads.topLikers)
    fillStub(FRIEND_LANE_PICKS, "username", STRING, 1, reads.username)
}

/**
 * Fills the stubs and hands each Reels page to [FRIEND_PICKS_FILTER] where the page and its fallback
 * meet, and each list the viewer's data source takes in to [FRIEND_PICKS_ADDED] first thing. With
 * [pages], the stubs that ask the Friends tab for its next page are filled too.
 */
internal fun BytecodePatchContext.pickFriends(
    page: ReelsPageSites,
    reads: FriendPicksReads,
    inserts: ReelsItemInserts,
    pages: ReelsViewerPages? = null,
) {
    fillFriendPicks(page, reads)
    pages?.let { fillReelsViewerPages(it, inserts) }
    filterReelsPage(page, FRIEND_PICKS_FILTER)
    filterReelsItemInserts(inserts, FRIEND_PICKS_ADDED)
}

/** The extension class every Reels tab filter shares, holding the stubs that ask a viewer for its next page. */
internal const val REELS_ADDS = "$EXTENSION_PACKAGE/reels/ReelsAdds;"

private const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
private const val MAP = "Ljava/util/Map;"

/** [REELS_ADDS]' stubs that ask a Reels viewer for its next page, with their parameters and answer. */
internal val REELS_VIEWER_PAGE_STUBS = mapOf(
    "viewerRegistries" to (emptyList<String>() to "Ljava/lang/Object;"),
    "viewerRegistriesLock" to (emptyList<String>() to "Ljava/lang/Object;"),
    "viewerContext" to (listOf("Ljava/lang/Object;") to "Ljava/lang/Object;"),
    "viewerModule" to (listOf("Ljava/lang/Object;") to "Ljava/lang/String;"),
    "loadNextPage" to (listOf("Ljava/lang/Object;") to "Z"),
)
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * How a Reels viewer is asked for its next page: the Friends tab's (#503) and the Reels tab's when a
 * filter leaves an add no reel (#921). Instagram keeps a registry per account, [registry], in the
 * static map [registries] under [lock], and each holds the viewer on screen in [current], a [context]
 * whose [items] is the data source the viewer shows and whose [load] is the viewer's own load of its
 * next page, the one its scroll runs.
 */
internal class ReelsViewerPages(
    val context: String,
    val items: FieldReference,
    val load: FieldReference,
    val registry: String,
    val registries: FieldReference,
    val lock: FieldReference,
    val current: FieldReference,
)

/**
 * Finds [ReelsViewerPages] by shape alone (459 dropped the context's toString, whose labels named its
 * fields on 458). The registry is the one class with one static Map, one static Object, a static
 * getter taking a UserSession and answering the registry, and a lookup by viewer session (a String)
 * answering the type of exactly one of its own fields: that type is the viewer context, and that
 * field the viewer on screen. The context's data source is its one field typed as an interface the
 * Reels viewer's data source [inserts] found implements (458's itemsProvider; the listener registry
 * beside it is a class that data source extends). Its load is the one Function0 field a method reads
 * and runs straight away without taking its answer, the way the scroll's trigger runs it (458's
 * loadNextPage). getFetchOffset beside it answers how far ahead to load, so its answer is always
 * taken: most builds hand the function to a static, and 460's x86 trigger (0nFF.A01 on 386614100)
 * runs it in place. Everything the extension reads is public. A failure names
 * [patch].
 */
internal fun BytecodePatchContext.findReelsViewerPages(inserts: ReelsItemInserts, patch: String = PATCH): ReelsViewerPages {
    fun refuse(detail: String): Nothing = throw PatchException("$patch: $detail")
    val extension = classDefByOrNull(REELS_ADDS) ?: refuse("the extension has no $REELS_ADDS")
    for ((stub, shape) in REELS_VIEWER_PAGE_STUBS) {
        val (parameters, returns) = shape
        if (extension.methods.none { it.isStaticStub(stub, parameters, returns) }) {
            refuse("the extension has no static $stub(${parameters.joinToString("")})$returns to fill")
        }
    }

    val holders = mutableListOf<Pair<ClassDef, String>>()
    classDefForEach { classDef ->
        val maps = classDef.fields.count { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == MAP }
        val locks = classDef.fields.count { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == OBJECT }
        if (maps != 1 || locks != 1) return@classDefForEach
        val getter = classDef.methods.any {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) &&
                it.returnType == classDef.type
        }
        if (!getter) return@classDefForEach
        val held = classDef.methods.filter {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(STRING)
        }.map { it.returnType }.distinct().filter { type ->
            classDef.fields.count { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type } == 1
        }
        held.singleOrNull()?.let { holders += classDef to it }
    }
    val (registry, context) = holders.singleOrNull() ?: refuse(
        "expected one registry of Reels viewers with a static map, lock and getter and a lookup by viewer session, found " +
            holders.map { it.first.type },
    )
    fun field(owner: ClassDef, wanted: (Field) -> Boolean): FieldReference {
        val field = owner.fields.single(wanted)
        return ImmutableFieldReference(owner.type, field.name, field.type)
    }
    val registries = field(registry) { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == MAP }
    val lock = field(registry) { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == OBJECT }
    val current = field(registry) { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == context }

    val viewer = classDefByOrNull(context) ?: refuse("$context isn't in this build")
    val sources = viewer.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && isA(inserts.dataSource, field.type) &&
            classDefByOrNull(field.type)?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } == true
    }
    if (sources.size != 1) {
        refuse("expected one field of $context holding the Reels viewer's data source ${inserts.dataSource} as an interface, found ${sources.size}")
    }
    val items = field(viewer) { it == sources.single() }
    val runs = classesReadingObjects(context, FUNCTION0).flatMap { it.methods }.flatMap { method ->
        val code = method.implementation?.instructions?.toList().orEmpty()
        code.indices.mapNotNull { at ->
            val run = code.getOrNull(at + 1) ?: return@mapNotNull null
            runRead(context, code[at], run).takeIf { code.getOrNull(at + 2)?.opcode != Opcode.MOVE_RESULT_OBJECT }
        }
    }.distinct()
    val loadName = runs.singleOrNull()
        ?: refuse("expected one $FUNCTION0 of $context read and run straight away, the viewer's load of its next page, found $runs")
    val load = field(viewer) { !AccessFlags.STATIC.isSet(it.accessFlags) && it.name == loadName && it.type == FUNCTION0 }

    for (type in listOf(context, registry.type, inserts.dataSource)) {
        if (!AccessFlags.PUBLIC.isSet((classDefByOrNull(type) ?: refuse("$type isn't in this build")).accessFlags)) {
            refuse("$type isn't public, so the extension can't reach it")
        }
    }
    for (read in listOf(items, load, registries, lock, current, inserts.moduleField)) {
        val owner = classDefBy(read.definingClass)
        val declared = owner.fields.single { it.name == read.name && it.type == read.type }
        if (!AccessFlags.PUBLIC.isSet(declared.accessFlags)) refuse("$read isn't public, so the extension can't reach it")
    }
    return ReelsViewerPages(context, items, load, registry.type, registries, lock, current)
}

/**
 * [findReelsViewerPages] for [patch], or null with a warning saying [without], what that patch does
 * instead when a list leaves its viewer no reel.
 */
internal fun BytecodePatchContext.findReelsViewerPagesOrWarn(
    inserts: ReelsItemInserts,
    patch: String = PATCH,
    without: String = "a Friends tab list with none of the picks keeps a reel",
): ReelsViewerPages? = try {
    findReelsViewerPages(inserts, patch)
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $patch goes in, and $without.")
    null
}

/**
 * Has a Reels tab add that [patch]'s filter leaves without a reel ask the viewer for its next page
 * (#921): fills [REELS_ADDS]' stubs, once for every filter that shares them. A build where the viewer
 * can't be found gets a warning, and such an add leaves the tab on its loading placeholder.
 */
internal fun BytecodePatchContext.askForReelsPages(inserts: ReelsItemInserts, patch: String) {
    if (reelsViewerPagesFilled()) return
    findReelsViewerPagesOrWarn(inserts, patch, "a list that leaves the Reels tab no reel leaves it on its loading placeholder")
        ?.let { fillReelsViewerPages(it, inserts) }
}

/** Whether another patch filled [REELS_ADDS]' stubs already: its registries stub reads the map. */
private fun BytecodePatchContext.reelsViewerPagesFilled(): Boolean {
    if (classDefByOrNull(REELS_ADDS) == null) return false
    val stub = mutableClassDefBy(REELS_ADDS).methods.firstOrNull { it.name == "viewerRegistries" } ?: return false
    return stub.implementation?.instructions?.any { it.opcode == Opcode.SGET_OBJECT } == true
}

/**
 * The name of the [FUNCTION0] field of [context] that [read] reads when [run], right after it, runs
 * what it read (`invoke-interface` of its `invoke()` on that register alone), or null.
 */
private fun runRead(context: String, read: Instruction, run: Instruction): String? {
    if (read.opcode != Opcode.IGET_OBJECT) return null
    val field = (read as ReferenceInstruction).reference as? FieldReference ?: return null
    if (field.definingClass != context || field.type != FUNCTION0) return null
    val called = (run as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (called.definingClass != FUNCTION0 || called.name != "invoke" || called.parameterTypes.isNotEmpty()) return null
    val held = (read as TwoRegisterInstruction).registerA
    val runsHeld = when (run.opcode) {
        Opcode.INVOKE_INTERFACE -> (run as FiveRegisterInstruction).let { it.registerCount == 1 && it.registerC == held }
        Opcode.INVOKE_INTERFACE_RANGE -> (run as RegisterRangeInstruction).let { it.registerCount == 1 && it.startRegister == held }
        else -> false
    }
    return field.name.takeIf { runsHeld }
}

/**
 * Fills [REELS_ADDS]' stubs that ask a Reels viewer for its next page: the registries map and its
 * lock, a registry's viewer on screen, the module name of the data source behind a viewer, read
 * through [inserts]' module field when it's the Reels viewer's, and a viewer's load, run when it has
 * one.
 */
internal fun BytecodePatchContext.fillReelsViewerPages(pages: ReelsViewerPages, inserts: ReelsItemInserts) {
    fillStub(
        REELS_ADDS, "viewerRegistries", OBJECT, 1,
        """
            sget-object v0, ${pages.registries}
            return-object v0
        """,
        emptyList(),
    )
    fillStub(
        REELS_ADDS, "viewerRegistriesLock", OBJECT, 1,
        """
            sget-object v0, ${pages.lock}
            return-object v0
        """,
        emptyList(),
    )
    fillStub(
        REELS_ADDS, "viewerContext", OBJECT, 2,
        """
            instance-of v0, p0, ${pages.registry}
            if-eqz v0, :none
            check-cast p0, ${pages.registry}
            iget-object v0, p0, ${pages.current}
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
    )
    fillStub(
        REELS_ADDS, "viewerModule", STRING, 2,
        """
            instance-of v0, p0, ${pages.context}
            if-eqz v0, :none
            check-cast p0, ${pages.context}
            iget-object p0, p0, ${pages.items}
            instance-of v0, p0, ${inserts.dataSource}
            if-eqz v0, :none
            check-cast p0, ${inserts.dataSource}
            iget-object v0, p0, ${inserts.moduleField}
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
    )
    fillStub(
        REELS_ADDS, "loadNextPage", "Z", 2,
        """
            instance-of v0, p0, ${pages.context}
            if-eqz v0, :none
            check-cast p0, ${pages.context}
            iget-object p0, p0, ${pages.load}
            if-eqz p0, :none
            invoke-interface { p0 }, $FUNCTION0->invoke()$OBJECT
            const/4 v0, 0x1
            return v0
            :none
            const/4 v0, 0x0
            return v0
        """,
    )
}
