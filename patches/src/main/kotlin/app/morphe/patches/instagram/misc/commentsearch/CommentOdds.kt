/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.commentsearch

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.comment.commentUserGetter
import app.morphe.patches.instagram.misc.comment.discovering
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.modelMediaCache
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.patches.instagram.stories.seen.userIdGetter
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val COMMENT_ODDS_STATUS = "commentOdds"

internal const val COMMENT_ODDS_NATIVE = "$EXTENSION_PACKAGE/comment/CommentOddsNative;"

/** The server's name of a comment's post id, which the comment's tree reads by its hash. */
internal const val COMMENT_POST_FIELD = "media_id"

/** The server's name of a post's comment count. */
internal const val POST_COMMENT_COUNT = "comment_count"

private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val STRING = "Ljava/lang/String;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val OBJECT = "Ljava/lang/Object;"
private const val MAP_GET = "Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;"
private const val PATCH = "Search comments"

/** The extension's stubs Giveaway odds fills, with what each takes and answers. */
private val ODDS_STUBS = listOf(
    Triple("author", listOf(OBJECT), STRING),
    Triple("post", listOf(OBJECT), STRING),
    Triple("viewer", listOf(OBJECT), STRING),
    Triple("comments", listOf(OBJECT, STRING), INTEGER),
)

/**
 * Where Giveaway odds (#1053) reads what it adds up, on top of Sort comments by likes' [sort]: the
 * comment's getter for who wrote it ([author], answering Instagram's account model) and for the id
 * of its post ([post]), the account model's id getter [userId], the comments screens' session
 * getter [session] and the session's account id getter [viewer], the posts cache's per-session
 * accessor [cache] and its read of one post by id [lookup], and the post's comment count getter
 * [count]. Nothing here is a new call in Instagram's code: the counting rides on the sort's two
 * calls and the line on Search comments' call from each comments screen.
 */
internal class CommentOddsSites(
    val sort: CommentSortSites,
    val author: MethodReference,
    val post: MethodReference,
    val userId: MethodReference,
    val session: MethodReference,
    val viewer: MethodReference,
    val cache: MethodReference,
    val lookup: MethodReference,
    val count: MethodReference,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds everything Giveaway odds needs on top of [sort], given the comments [screens], before
 * anything changes. The comment's writer is the account getter its tree-backed class answers the
 * field its "user" read is stored in, as Copy comment finds it, and its post the getter reading
 * [COMMENT_POST_FIELD] by its hash, both declared on the comment's interface. A screen's session
 * comes from the public getSession() every comments screen inherits from one class. The posts
 * cache is the class the models' resolver names; its accessor is its one public static method
 * taking the session and answering the cache, and its read of one post the one public method
 * taking a String and answering a post that asks its map for it, as Instagram's own comment
 * posting does with the comments sheet's post id. The count getter comes last, since on builds
 * that keep a post's fields in a holder finding it writes the getter.
 */
internal fun findCommentOdds(sort: CommentSortSites, screens: List<String>): CommentOddsSites {
    val native = classDefByOrNull(COMMENT_ODDS_NATIVE) ?: refuse("$COMMENT_ODDS_NATIVE isn't in the extension")
    for ((name, parameters, returns) in ODDS_STUBS) {
        if (native.methods.none { it.isStaticStub(name, parameters, returns) }) {
            refuse("$COMMENT_ODDS_NATIVE has no static $name(${parameters.joinToString("")})$returns")
        }
    }
    val comment = classDefByOrNull(sort.comment) ?: refuse("${sort.comment} isn't in this build")
    val tree = classDefByOrNull(sort.tree) ?: refuse("${sort.tree} isn't in this build")
    val author = discovering(PATCH) { commentUserGetter(comment, tree) }
    val postGetter = pandoGetter(PATCH, sort.tree, COMMENT_POST_FIELD, STRING)
    val post = comment.methods.singleOrNull { it.name == postGetter.name && it.parameterTypes.isEmpty() && it.returnType == STRING }
        ?: refuse("${sort.comment} has no getter ${postGetter.name} for $COMMENT_POST_FIELD")
    val user = classDefByOrNull(USER) ?: refuse("this build has no $USER")
    if (!AccessFlags.PUBLIC.isSet(user.accessFlags)) refuse("$USER isn't public")
    val userId = userIdGetter { refuse(it) }

    val session = sessionGetter(screens)
    val sessionClass = classDefByOrNull(USER_SESSION) ?: refuse("this build has no $USER_SESSION")
    if (!AccessFlags.PUBLIC.isSet(sessionClass.accessFlags)) refuse("$USER_SESSION isn't public")
    val viewer = sessionClass.methods.singleOrNull {
        it.name == "getUserId" && it.parameterTypes.isEmpty() && it.returnType == STRING && it.publicInstance()
    } ?: refuse("$USER_SESSION has no public getUserId()")

    val cacheType = modelMediaCache
    val cache = classDefByOrNull(cacheType) ?: refuse("this build has no posts cache $cacheType")
    if (!AccessFlags.PUBLIC.isSet(cache.accessFlags)) refuse("the posts cache $cacheType isn't public")
    val accessors = cache.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) && it.returnType == cacheType &&
            it.parameterTypes.map(CharSequence::toString) == listOf(USER_SESSION)
    }
    val accessor = accessors.singleOrNull()
        ?: refuse("expected one public static method of $cacheType taking the session, found ${accessors.size}")
    val lookups = cache.methods.filter { method ->
        method.publicInstance() && method.returnType == MEDIA && method.parameterTypes.map(CharSequence::toString) == listOf(STRING) &&
            method.readOnly().implementation?.instructions?.any { (it as? ReferenceInstruction)?.reference?.toString() == MAP_GET } == true
    }
    val lookup = lookups.singleOrNull()
        ?: refuse("expected one public method of $cacheType reading a post by id from its map, found ${lookups.size}")

    val media = classDefByOrNull(MEDIA) ?: refuse("this build has no $MEDIA")
    if (!AccessFlags.PUBLIC.isSet(media.accessFlags)) refuse("$MEDIA isn't public")
    val count = pandoGetter(PATCH, MEDIA, POST_COMMENT_COUNT, INTEGER)
    if (!AccessFlags.PUBLIC.isSet(count.accessFlags)) refuse("$MEDIA->${count.name} isn't public")
    return CommentOddsSites(
        sort, author.reference(), post.reference(), userId.reference(), session, viewer.reference(),
        accessor.reference(), lookup.reference(), count.reference(),
    )
}

/** [findCommentOdds], or null with a note, so Search comments goes in without Giveaway odds. */
internal fun findCommentOddsOrWarn(sort: CommentSortSites, screens: List<String>): CommentOddsSites? = try {
    findCommentOdds(sort, screens)
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $PATCH goes in without Giveaway odds.")
    null
}

/**
 * The public getSession() answering the session that each of [screens] inherits, which must be one
 * method of one public class for the extension to call it on any of them.
 */
private fun sessionGetter(screens: List<String>): MethodReference {
    val getters = screens.map { screen ->
        var type: String? = screen
        val seen = mutableSetOf<String>()
        var getter: Method? = null
        while (getter == null && type != null && seen.add(type)) {
            val classDef = classDefByOrNull(type) ?: break
            getter = classDef.methods.singleOrNull {
                it.name == "getSession" && it.parameterTypes.isEmpty() && it.returnType == USER_SESSION && it.publicInstance()
            }
            type = classDef.superclass
        }
        getter ?: refuse("the comments screen $screen has no public getSession() answering the session")
    }
    val owners = getters.map { it.definingClass }.distinct()
    val owner = owners.singleOrNull() ?: refuse("the comments screens take their session from ${owners.size} classes: $owners")
    if (!AccessFlags.PUBLIC.isSet(classDefBy(owner).accessFlags)) refuse("$owner, which keeps the screens' session, isn't public")
    return getters.first().reference()
}

/**
 * Fills the extension's four reads: who wrote a comment (its account's id), the post a comment is
 * on, the signed-in account's id from a comments screen's session, and the comment count of the
 * post the posts cache keeps for that session under an id. Each answers null for anything it
 * can't read.
 */
internal fun applyCommentOdds(sites: CommentOddsSites) {
    val comment = sites.sort.comment
    val session = sites.session.definingClass
    fillStub(COMMENT_ODDS_NATIVE, "author", STRING, 2, """
        instance-of v0, p0, $comment
        if-eqz v0, :none
        check-cast p0, $comment
        invoke-interface { p0 }, ${sites.author}
        move-result-object p0
        if-eqz p0, :none
        invoke-virtual { p0 }, ${sites.userId}
        move-result-object p0
        return-object p0
        :none
        const/4 v0, 0x0
        return-object v0
    """)
    fillStub(COMMENT_ODDS_NATIVE, "post", STRING, 2, """
        instance-of v0, p0, $comment
        if-eqz v0, :none
        check-cast p0, $comment
        invoke-interface { p0 }, ${sites.post}
        move-result-object p0
        return-object p0
        :none
        const/4 v0, 0x0
        return-object v0
    """)
    fillStub(COMMENT_ODDS_NATIVE, "viewer", STRING, 2, """
        instance-of v0, p0, $session
        if-eqz v0, :none
        check-cast p0, $session
        invoke-virtual { p0 }, ${sites.session}
        move-result-object p0
        if-eqz p0, :none
        invoke-virtual { p0 }, ${sites.viewer}
        move-result-object p0
        return-object p0
        :none
        const/4 v0, 0x0
        return-object v0
    """)
    fillStub(COMMENT_ODDS_NATIVE, "comments", INTEGER, 3, """
        instance-of v0, p0, $session
        if-eqz v0, :none
        if-eqz p1, :none
        check-cast p0, $session
        invoke-virtual { p0 }, ${sites.session}
        move-result-object p0
        if-eqz p0, :none
        invoke-static { p0 }, ${sites.cache}
        move-result-object p0
        if-eqz p0, :none
        invoke-virtual { p0, p1 }, ${sites.lookup}
        move-result-object p0
        if-eqz p0, :none
        invoke-virtual { p0 }, ${sites.count}
        move-result-object p0
        return-object p0
        :none
        const/4 v0, 0x0
        return-object v0
    """, listOf(OBJECT, STRING))
}

private fun Method.publicInstance() = AccessFlags.PUBLIC.isSet(accessFlags) && !AccessFlags.STATIC.isSet(accessFlags)

private fun Method.reference(): MethodReference = ImmutableMethodReference(definingClass, name, parameterTypes, returnType)
