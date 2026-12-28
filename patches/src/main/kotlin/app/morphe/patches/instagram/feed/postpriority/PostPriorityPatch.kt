/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.postpriority

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.ads.adDetailsGetter
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.mediaIdGetter
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.feed.findFeedItemHelper
import app.morphe.patches.instagram.feed.home.HomeFeedResponseFingerprint
import app.morphe.patches.instagram.feed.suggested.itemPost
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Post priority"
internal const val POST_PRIORITY = "$EXTENSION_PACKAGE/feed/PostPriority;"
internal const val POST_PRIORITY_ORDER = "$POST_PRIORITY->order(Ljava/util/List;)Ljava/util/List;"

/** The key of the list of items in Home's feed response. */
internal const val FEED_ITEMS = "feed_items"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"

/**
 * Moves new posts from the accounts on the user's list to the top of each page of Home as Instagram
 * sends it. Home's feed response parser reads the "feed_items" list into an ArrayList, item by item
 * through the feed item helper, and keeps it in a List field of the response once the last item is in:
 * that store fixes the page's order. The hook hands the list to PostPriority.order right before it,
 * which gives it back as it came unless the page holds a new post from an account on the list. In the
 * default selection with its switch off and an empty list. Asked for in #1279.
 */
@Suppress("unused")
val postPriorityPatch = patch(
    name = "Post priority",
    description = "Moves new posts from the accounts on your list to the top of each page of your home feed as " +
        "Instagram sends it. The rest stays in Instagram's order. Starts off. Turn it on and type the accounts in " +
        "HushGram settings > Feed.",
) {
    category("Feed")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("postPriority")
        val page = findHomePageList(PATCH)
        val reads = findPostReads(PATCH)
        reads.write()
        page.write()
        enableStatus("postPriority")
    }
}

private fun refuse(patch: String, detail: String): Nothing = throw PatchException("$patch: $detail")

/**
 * Where Home's feed response parser keeps a page's items: [parser], the index [store] of its one
 * iput-object of a List field in the "feed_items" branch, and the [register] holding the ArrayList
 * the branch filled.
 */
internal class HomePageList(val parser: MutableMethod, val store: Int, val register: Int) {
    /**
     * Hands the list to [POST_PRIORITY_ORDER] right before the store keeps it. The loop that fills the
     * list leaves by a branch onto the store, so the hook goes in at its control flow label and the
     * branch runs it. The extension answers the same ArrayList or a new one.
     */
    fun write() {
        parser.addInstructionsAtControlFlowLabel(
            store,
            """
                invoke-static/range { v$register .. v$register }, $POST_PRIORITY_ORDER
                move-result-object v$register
                check-cast v$register, $ARRAY_LIST
            """,
        )
    }
}

/**
 * Finds [HomePageList] in Home's feed response parser: between its one load of [FEED_ITEMS] and the
 * next string it loads, the one iput-object of a List field, whose register an ArrayList made there
 * fills. Anything else stops [patch], since another shape could keep the list somewhere the hook
 * doesn't see.
 */
internal fun findHomePageList(patch: String): HomePageList {
    val parser = uniqueMethod(patch, "Home's feed response parser", HomeFeedResponseFingerprint)
    val code = parser.implementation?.instructions?.toList() ?: refuse(patch, "Home's feed response parser has no code")
    val anchors = code.indices.filter { code[it].loadedString() == FEED_ITEMS }
    val start = anchors.singleOrNull() ?: refuse(patch, "expected Home's feed response parser to load $FEED_ITEMS once, found ${anchors.size}")
    val end = (start + 1 until code.size).firstOrNull { code[it].loadedString() != null } ?: code.size
    val stores = (start + 1 until end).filter { index ->
        code[index].opcode == Opcode.IPUT_OBJECT && (code[index].reference() as? FieldReference)?.type == LIST
    }
    val store = stores.singleOrNull()
        ?: refuse(patch, "expected one store of a List in the $FEED_ITEMS branch of Home's feed response parser, found ${stores.size}")
    val register = (code[store] as TwoRegisterInstruction).registerA
    if (register > 255) refuse(patch, "the $FEED_ITEMS list sits in v$register, past what move-result-object reaches")
    val made = (start + 1 until store).filter { index ->
        code[index].opcode == Opcode.NEW_INSTANCE && (code[index] as OneRegisterInstruction).registerA == register
    }
    val list = made.singleOrNull()
        ?: refuse(patch, "expected the $FEED_ITEMS list to be made once in v$register before it's kept, found ${made.size}")
    val type = (code[list].reference() as TypeReference).type
    if (type != ARRAY_LIST) refuse(patch, "the $FEED_ITEMS list is a $type, not an ArrayList")
    return HomePageList(parser, store, register)
}

/**
 * What the extension's stubs read from a feed item and its post: the item's type and post field, and
 * Media's ad details, user, taken_at, has_liked and id getters, with the user's username getter.
 */
internal class PostReads(
    private val itemType: String,
    private val post: FieldReference,
    private val adDetails: Method,
    private val owner: Method,
    private val username: Method,
    private val takenAt: Method,
    private val hasLiked: Method,
    private val mediaId: Method,
) {
    /** Fills the six stubs. Each way out of a stub returns on its own, so p0 never merges two types at one return. */
    fun write() {
        fillStub(POST_PRIORITY, "itemPost", OBJECT, 2, """
            instance-of v0, p0, $itemType
            if-nez v0, :item
            const/4 v0, 0x0
            return-object v0
            :item
            check-cast p0, $itemType
            iget-object p0, p0, ${post.definingClass}->${post.name}:${post.type}
            return-object p0
        """)
        fillStub(POST_PRIORITY, "sponsored", "I", 2, """
            check-cast p0, ${adDetails.definingClass}
            ${call(adDetails)}
            move-result-object p0
            if-nez p0, :ad
            const/4 p0, 0x0
            return p0
            :ad
            const/4 p0, 0x1
            return p0
        """)
        fillStub(POST_PRIORITY, "author", STRING, 2, """
            check-cast p0, ${owner.definingClass}
            ${call(owner)}
            move-result-object p0
            if-nez p0, :user
            const/4 p0, 0x0
            return-object p0
            :user
            ${call(username)}
            move-result-object p0
            return-object p0
        """)
        fillStub(POST_PRIORITY, "takenAt", "Ljava/lang/Long;", 2, """
            check-cast p0, ${takenAt.definingClass}
            ${call(takenAt)}
            move-result-object p0
            return-object p0
        """)
        fillStub(POST_PRIORITY, "liked", "I", 2, """
            check-cast p0, ${hasLiked.definingClass}
            ${call(hasLiked)}
            move-result-object p0
            if-nez p0, :boxed
            const/4 p0, 0x0
            return p0
            :boxed
            invoke-virtual { p0 }, Ljava/lang/Boolean;->booleanValue()Z
            move-result p0
            return p0
        """)
        fillStub(POST_PRIORITY, "mediaId", STRING, 2, """
            check-cast p0, ${mediaId.definingClass}
            ${call(mediaId)}
            move-result-object p0
            return-object p0
        """)
    }

    private fun call(getter: Method) = "invoke-virtual { p0 }, ${getter.definingClass}->${getter.name}()${getter.returnType}"
}

/** The stub names [PostReads] fills, each a static method taking an Object, with what it answers. */
internal val POST_STUBS = mapOf(
    "itemPost" to OBJECT, "sponsored" to "I", "author" to STRING,
    "takenAt" to "Ljava/lang/Long;", "liked" to "I", "mediaId" to STRING,
)

/** Finds [PostReads], refusing [patch] when a stub, a getter or a public class it needs is missing. */
internal fun findPostReads(patch: String): PostReads {
    val extension = classDefByOrNull(POST_PRIORITY) ?: refuse(patch, "the extension has no $POST_PRIORITY")
    POST_STUBS.forEach { (name, returns) ->
        if (extension.methods.none { it.isStaticStub(name, listOf(OBJECT), returns) }) {
            refuse(patch, "the extension has no static $name(Object)$returns to fill")
        }
    }
    val (itemType, _) = findFeedItemHelper(patch, emptyList())
    val post = itemPost(itemType, patch)
    val adDetails = adDetailsGetter(patch)
    val owner = publicGetter(patch, MEDIA, "user", USER)
    val username = publicGetter(patch, USER, "username", STRING)
    val takenAt = publicGetter(patch, MEDIA, "taken_at", "Ljava/lang/Long;")
    val hasLiked = publicGetter(patch, MEDIA, "has_liked", "Ljava/lang/Boolean;")
    val mediaId = mediaIdGetter() ?: refuse(patch, "$MEDIA has no id getter")
    return PostReads(itemType, post, adDetails, owner, username, takenAt, hasLiked, mediaId)
}

/** [type]'s getter for [field], which the extension calls, so it and [type] have to be public. */
private fun publicGetter(patch: String, type: String, field: String, returns: String): Method {
    val getter = pandoGetter(patch, type, field, returns)
    val owner = classDefByOrNull(type) ?: refuse(patch, "$type isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) {
        refuse(patch, "$type->${getter.name} isn't public, so the extension can't reach it")
    }
    return getter
}

private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

private fun Instruction.loadedString(): String? =
    if (opcode != Opcode.CONST_STRING && opcode != Opcode.CONST_STRING_JUMBO) null
    else (reference() as? StringReference)?.string
