/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.packageMetadata
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/*
 * Up to 457 Instagram kept the names of its post and account models, com.instagram.feed.media.Media
 * and com.instagram.user.model.User, and of the caches and helpers named after them. 458's Redex
 * renamed all of them (Media is LX/05uN; in 458.0.0.58.163, User is LX/05lX;). Each model still
 * makes its live tree from its schema's type name in its constructor, the name loaded right before
 * the call to LiveTreeJNI.create, which no other constructor does, so that names the class in every
 * build. A build that still has the old name (457, and the tests' small stand-ins) answers it.
 */

/** The post model's name up to 457. */
internal const val NAMED_MEDIA = "Lcom/instagram/feed/media/Media;"

/** The account model's name up to 457. */
internal const val NAMED_USER = "Lcom/instagram/user/model/User;"

/** The accounts cache's name up to 457. */
internal const val NAMED_USER_CACHE = "Lcom/instagram/user/model/UserCache;"

/** The posts cache's name up to 457. */
internal const val NAMED_MEDIA_CACHE = "Lcom/instagram/feed/media/MediaCache;"

/** The posts' static helpers' name up to 457. */
internal const val NAMED_MEDIA_HELPERS = "Lcom/instagram/feed/media/MediaExtKt;"

internal const val LIVE_TREE = "Lcom/instagram/pando/livetree/LiveTreeJNI;"

/** Instagram's post, reel or story model in this build. */
internal val modelMedia: String get() = models().media

/** Instagram's account model in this build. */
internal val modelUser: String get() = models().user

/**
 * The accounts cache in this build: the class keeping one account per id for a session, which
 * says "UserCache getOrPut called with empty String" when asked for an empty id.
 */
internal val modelUserCache: String get() = models().userCache

/**
 * The posts cache in this build: the class turning a server's tree into a cached post, its one
 * method taking (NodeViewScope, TreeJNI, String, Function0, Function1) and answering a post.
 */
internal val modelMediaCache: String get() = models().mediaCache

/**
 * The class of the posts' static helpers in this build (MediaExtKt up to 457): the one class
 * with a static method taking a post and an int and answering that item of the post's list of
 * pages. Up to 459 a second one there answered the post itself where there's no such page; 460's
 * Redex put it into its callers.
 */
internal val modelMediaHelpers: String get() = models().mediaHelpers

/** Whether [reference] is the live tree's create, whatever its parameters in this build. */
internal fun MethodReference.isLiveTreeCreate() = definingClass == LIVE_TREE && name == "create"

/**
 * One run's models, each worked out the first time a patch asks. Each property is read through
 * [models], which keys them on the run, so whenever one is worked out it searches that run's classes.
 */
internal class ModelTypes {
    val media: String by lazy { model(NAMED_MEDIA, "XDTMediaDict") }
    val user: String by lazy { model(NAMED_USER, "XDTUserDict") }
    val userCache: String by lazy {
        named(NAMED_USER_CACHE) ?: singleOr(NAMED_USER_CACHE, "accounts cache", classesLoadingString(USER_CACHE_EMPTY_ID).map { it.type })
    }
    val mediaCache: String by lazy {
        named(NAMED_MEDIA_CACHE) ?: single(
            "posts cache",
            classesCalling(media, "<init>").filter { classDef ->
                classDef.methods.any { it.returnType == media && it.parameterTypes.map(Any::toString) == CACHE_PUT }
            }.map { it.type },
        )
    }
    val mediaHelpers: String by lazy {
        named(NAMED_MEDIA_HELPERS) ?: singleOr(
            NAMED_MEDIA_HELPERS,
            "posts' helpers",
            classesCallingInto(media).filter { classDef ->
                classDef.methods.any { it.isPageLookup(media) && it.takesAnItem() }
            }.map { it.type },
        )
    }
}

private const val USER_CACHE_EMPTY_ID = "UserCache getOrPut called with empty String"

private val CACHE_PUT = listOf(
    "Lcom/facebook/pando/NodeViewScope;",
    "Lcom/facebook/pando/TreeJNI;",
    "Ljava/lang/String;",
    "Lkotlin/jvm/functions/Function0;",
    "Lkotlin/jvm/functions/Function1;",
)

private fun Method.isPageLookup(media: String) = AccessFlags.STATIC.isSet(accessFlags) && returnType == media &&
    parameterTypes.map(Any::toString) == listOf(media, "I")

/** Whether this takes one item of a list itself. */
private fun Method.takesAnItem() = implementation?.instructions?.any {
    ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == "Ljava/util/List;->get(I)Ljava/lang/Object;"
} == true

private val resolved = java.util.WeakHashMap<Any, ModelTypes>()

private fun models(): ModelTypes = synchronized(resolved) {
    resolved.getOrPut(packageMetadata) { ModelTypes() }
}

private fun named(type: String): String? = type.takeIf { classDefByOrNull(it) != null }

private fun single(what: String, types: List<String>): String = types.distinct().singleOrNull()
    ?: throw PatchException("expected one class for Instagram's $what, found ${if (types.isEmpty()) "none" else types.distinct().joinToString()}")

/**
 * [single], except that finding none answers the old name [named], as [model] does: a patch looking
 * for calls into it finds none and stops as it did before. Two still stop the patch here.
 */
private fun singleOr(named: String, what: String, types: List<String>): String =
    if (types.isEmpty()) named else single(what, types)

/**
 * The model named [named] up to 457, or the one class whose constructor loads [typeName] right
 * before the live tree's create. When no class does, the old name: a patch looking it up finds
 * nothing and stops as it did before. Two such classes stop the patch here.
 */
private fun model(named: String, typeName: String): String {
    named(named)?.let { return it }
    val models = classesLoadingString(typeName).filter { classDef ->
        classDef.methods.any { it.name == "<init>" && it.makesLiveTree(typeName) }
    }.map { it.type }
    return if (models.isEmpty()) named else single("$typeName model", models)
}

private fun Method.makesLiveTree(typeName: String): Boolean {
    val code = readOnly().implementation?.instructions?.toList() ?: return false
    return code.indices.any { at ->
        val load = code[at]
        (load.opcode == Opcode.CONST_STRING || load.opcode == Opcode.CONST_STRING_JUMBO) &&
            ((load as ReferenceInstruction).reference as StringReference).string == typeName &&
            ((code.getOrNull(at + 1) as? ReferenceInstruction)?.reference as? MethodReference)?.isLiveTreeCreate() == true
    }
}
