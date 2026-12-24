/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.friendship

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.IS_LOADING
import app.morphe.patches.instagram.misc.extension.loadingQuestion
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

internal const val UNFOLLOWERS = "$EXTENSION_PACKAGE/profile/Unfollowers;"

/** The status of Recent unfollowers (#208), which a build can lack while the Following list switches go in. */
internal const val UNFOLLOWERS_STATUS = "unfollowers"

/** The user model's keys of an account's follower count and its username, which their getters load by hash. */
internal const val FOLLOWER_COUNT = "follower_count"
internal const val USERNAME = "username"

/**
 * The user model's keys of how many accounts it follows and whether it's private, for the follow
 * dates and the public or private filter (#847). A build missing either leaves those to do nothing.
 */
internal const val FOLLOWING_COUNT = "following_count"
internal const val IS_PRIVATE = "is_private"

private const val BOOLEAN = "Ljava/lang/Boolean;"

private const val INTEGER = "Ljava/lang/Integer;"

/**
 * What Recent unfollowers reads from a follow list's state holder, the row builder's class: its pager
 * and the pager's answer to whether there are more accounts to load, its account of the list's owner,
 * and the user model's getters of a follower count and a username.
 */
internal class FollowersParts(
    val builder: String,
    val pager: FieldReference,
    val hasMore: String,
    /** The builder's account of the list's owner, up to 457; null when it's looked up ([ownerLookup]). */
    val owner: FieldReference?,
    val followerCount: String,
    val username: String,
    val followingCount: String? = null,
    val isPrivate: String? = null,
    /** From 458, how the owner's account is looked up instead. */
    val ownerLookup: OwnerLookup? = null,
)

/**
 * How the list owner's account is looked up on a build whose row builder doesn't keep it: the
 * builder's [session] and list [data], the owner's [id] the data keeps, the accounts [cache] for a
 * session, and the cache's account for an id ([byId]).
 */
internal class OwnerLookup(
    val session: FieldReference,
    val data: FieldReference,
    val id: FieldReference,
    val cache: MethodReference,
    val byId: MethodReference,
)

/**
 * Finds, in the class of the follow list's row builder ([findFollowOrder]):
 * - the pager, its one public field whose interface has [loadingQuestion]'s answer, isLoading();
 * - whether it has more to load, the one other `()Z` method of that interface the row builder asks,
 *   which on 451 decides whether a Load more row goes at the end;
 * - the list owner's account, its one public [USER] field.
 *
 * The follower count and the username are the user model's getters that load [FOLLOWER_COUNT] and
 * [USERNAME] ([pandoGetter]). Fails when any of them isn't there, there's more than one, or the
 * extension can't reach it, since that's an update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findFollowersParts(order: FollowOrder): FollowersParts {
    val builderClass = classDefBy(order.type)
    val builder = builderClass.methods.single {
        it.name == order.name && it.parameterTypes.map(CharSequence::toString) == order.parameters
    }
    val asksLoading = mutableMapOf<String, String>()
    val pagers = builderClass.fields.filter { field ->
        if (AccessFlags.STATIC.isSet(field.accessFlags) || !AccessFlags.PUBLIC.isSet(field.accessFlags)) return@filter false
        val pager = classDefByOrNull(field.type) ?: return@filter false
        if (!AccessFlags.INTERFACE.isSet(pager.accessFlags)) return@filter false
        val question = loadingQuestion(pager) ?: return@filter false
        asksLoading[pager.type] = question
        true
    }
    val pager = pagers.singleOrNull()
        ?: refuse("expected ${order.type} to keep one public pager declaring $IS_LOADING(), found ${pagers.size}")
    val pagerClass = classDefBy(pager.type)
    if (!AccessFlags.PUBLIC.isSet(pagerClass.accessFlags)) refuse("${pager.type} isn't public, so the extension can't reach it")

    val asked = builder.implementation!!.instructions.mapNotNull { instruction ->
        val called = instruction.methodReference() ?: return@mapNotNull null
        val onPager = (instruction.opcode == Opcode.INVOKE_INTERFACE || instruction.opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
            called.definingClass == pager.type && called.parameterTypes.isEmpty() && called.returnType == "Z"
        if (onPager && called.name != asksLoading[pager.type]) called.name else null
    }.distinct()
    val hasMore = asked.singleOrNull()
        ?: refuse("expected ${order.type}->${order.name} to ask its pager one question, found $asked")

    val owners = builderClass.instanceFields(USER)
    if (owners.size > 1) refuse("expected ${order.type} to keep one public $USER, the list's owner, found ${owners.size}")
    val owner = owners.singleOrNull()
    val lookup = if (owner == null) ownerLookup(builderClass) else null
    if (owner == null && lookup == null) {
        refuse("expected ${order.type} to keep one public $USER, the list's owner, or one $USER_SESSION and one $FOLLOW_LIST_DATA to look it up with")
    }
    val count = pandoGetter(PATCH, USER, FOLLOWER_COUNT, INTEGER)
    val username = pandoGetter(PATCH, USER, USERNAME, STRING)
    val userClass = classDefBy(USER)
    if (!AccessFlags.PUBLIC.isSet(userClass.accessFlags)) refuse("$USER isn't public, so the extension can't reach it")
    listOf(count, username).forEach { getter ->
        if (!AccessFlags.PUBLIC.isSet(getter.accessFlags)) refuse("$USER->${getter.name} isn't public")
    }

    val following = optionalGetter(FOLLOWING_COUNT, INTEGER)
    val private = optionalGetter(IS_PRIVATE, BOOLEAN)
    return FollowersParts(order.type, pager, hasMore, owner, count.name, username.name, following, private, lookup)
}

/**
 * From 458 the row builder keeps no account of the list's owner (`LX/0RdX;` on 386421780), only the
 * signed-in session and the list's data, and the list's config looks the owner up from those: the
 * accounts cache a static `(UserSession)` call answers, asked for the account of the owner's id the
 * list's data keeps (`LX/0ReH;->A05` hands `FollowListData->A02` to `LX/02dw;->A08`). The builder's
 * one public session and one public list data with the one such look-up among the builder's methods
 * and those of the classes it keeps that keep a list data; null when the builder keeps no session or
 * no list data. Fails when the look-up isn't there or there's more than one.
 */
private fun BytecodePatchContext.ownerLookup(builderClass: ClassDef): OwnerLookup? {
    val session = builderClass.instanceFields(USER_SESSION).singleOrNull() ?: return null
    val data = builderClass.instanceFields(FOLLOW_LIST_DATA).singleOrNull() ?: return null
    val kept = builderClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { classDefByOrNull(it.type) }
        .filter { keeper -> keeper.fields.any { it.type == FOLLOW_LIST_DATA && !AccessFlags.STATIC.isSet(it.accessFlags) } }
    val lookups = (listOf(builderClass) + kept).distinctBy { it.type }.flatMap { it.methods }.flatMap { ownerLookupsIn(it, session, data) }
        .distinctBy { "${it.id} ${it.cache} ${it.byId}" }
    val lookup = lookups.singleOrNull()
        ?: refuse("expected one look-up of the list owner's account by the id its $FOLLOW_LIST_DATA keeps, found ${lookups.size}")
    // The stub reaches these from the extension, outside Instagram's packages.
    val cacheClass = classDefByOrNull(lookup.cache.definingClass) ?: refuse("${lookup.cache.definingClass} isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(cacheClass.accessFlags)) refuse("${cacheClass.type} isn't public, so the extension can't reach it")
    for (called in listOf(lookup.cache, lookup.byId)) {
        val method = cacheClass.methods.singleOrNull {
            it.name == called.name && it.parameterTypes.map(CharSequence::toString) == called.parameterTypes.map(CharSequence::toString) &&
                it.returnType == called.returnType
        } ?: refuse("$called isn't in this build")
        if (!AccessFlags.PUBLIC.isSet(method.accessFlags)) refuse("$called isn't public, so the extension can't call it")
    }
    val dataClass = classDefByOrNull(FOLLOW_LIST_DATA) ?: refuse("$FOLLOW_LIST_DATA isn't in this build")
    if (dataClass.instanceFields(STRING).none { it.name == lookup.id.name }) refuse("${lookup.id} isn't public, so the extension can't read it")
    if (!AccessFlags.PUBLIC.isSet(builderClass.accessFlags)) refuse("${builderClass.type} isn't public, so the extension can't reach it")
    return lookup
}

/**
 * The look-ups in [method] of an account by a [FOLLOW_LIST_DATA] String: a `(String)User` call on
 * the answer of a static `(UserSession)` call answering the class that call's on, handed what was
 * last read from a list data's String field.
 */
private fun BytecodePatchContext.ownerLookupsIn(method: Method, session: FieldReference, data: FieldReference): List<OwnerLookup> {
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    fun lastWrite(before: Int, register: Int) = (before - 1 downTo 0).firstOrNull { back ->
        code[back].opcode.setsRegister() && (code[back] as? OneRegisterInstruction)?.registerA == register
    }
    return code.indices.mapNotNull { at ->
        val byId = code[at].methodReference()
        if (code[at].opcode != Opcode.INVOKE_VIRTUAL || byId == null || byId.returnType != USER ||
            byId.parameterTypes.map(CharSequence::toString) != listOf(STRING)
        ) {
            return@mapNotNull null
        }
        val (cacheRegister, idRegister) = code[at].namedRegisters().takeIf { it.size == 2 } ?: return@mapNotNull null
        val idRead = lastWrite(at, idRegister) ?: return@mapNotNull null
        val id = code[idRead].fieldReference()
        if (code[idRead].opcode != Opcode.IGET_OBJECT || id == null || id.definingClass != FOLLOW_LIST_DATA || id.type != STRING) {
            return@mapNotNull null
        }
        val cached = lastWrite(at, cacheRegister)?.takeIf { it > 0 && code[it].opcode == Opcode.MOVE_RESULT_OBJECT } ?: return@mapNotNull null
        val cache = code[cached - 1].methodReference()
        if (code[cached - 1].opcode != Opcode.INVOKE_STATIC || cache == null || cache.returnType != byId.definingClass ||
            cache.parameterTypes.map(CharSequence::toString) != listOf(USER_SESSION)
        ) {
            return@mapNotNull null
        }
        OwnerLookup(session, data, id, cache, byId)
    }
}

/**
 * The name of the user model's public getter loading [key], or null with a warning when there isn't
 * exactly one: the follow dates or the filter it's for then leave the lists alone.
 */
private fun BytecodePatchContext.optionalGetter(key: String, returns: String): String? = try {
    val getter = pandoGetter(PATCH, USER, key, returns)
    if (!AccessFlags.PUBLIC.isSet(getter.accessFlags)) refuse("$USER->${getter.name} isn't public")
    getter.name
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Recent unfollowers goes in, and what reads $key leaves the lists alone.")
    null
}

/**
 * The parts of Recent unfollowers, or null with a warning in the patch log when this build's list
 * doesn't match. It's a switch of its own, off to start, so a list that moved leaves it out rather
 * than the Following list switches or the profile label; settings then don't offer it.
 */
internal fun BytecodePatchContext.followersPartsOrWarn(order: FollowOrder): FollowersParts? = try {
    findFollowersParts(order)
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. The Following list switches go in without Recent unfollowers.")
    null
}

/** The stubs of Recent unfollowers, found before anything changes, and the step that fills them. */
internal class FollowersStubs(
    private val extension: MutableClass,
    private val listHasMore: MutableMethod,
    private val listOwner: MutableMethod,
    private val followerCount: MutableMethod,
    private val username: MutableMethod,
    private val followingCount: MutableMethod,
    private val isPrivate: MutableMethod,
    private val userType: String,
) {
    fun fill(found: FollowersParts) {
        // Each way out of a stub answering a Boolean returns on its own (see FriendshipStubs).
        listHasMore.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${found.builder}
                iget-object p0, p0, ${found.pager}
                if-nez p0, :paged
                const/4 p0, 0x0
                return-object p0
                :paged
                invoke-interface { p0 }, ${found.pager.type}->${found.hasMore}()Z
                move-result p0
                invoke-static { p0 }, Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;
                move-result-object p0
                return-object p0
            """,
        )
        // Answers an Object.
        val lookup = found.ownerLookup
        if (found.owner != null) {
            listOwner.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, ${found.builder}
                    iget-object p0, p0, ${found.owner}
                    return-object p0
                """,
            )
        } else if (lookup != null) {
            // The look-up needs a local besides p0, which the stub's own `return null` may not have (D8
            // builds it in p0 alone), so the stub becomes a body of two registers holding only the look-up.
            extension.methods.remove(listOwner)
            val widened = ImmutableMethod(
                listOwner.definingClass, listOwner.name, listOwner.parameters, listOwner.returnType, listOwner.accessFlags,
                listOwner.annotations, listOwner.hiddenApiRestrictions, ImmutableMethodImplementation(2, emptyList(), null, null),
            ).toMutable()
            extension.methods.add(widened)
            widened.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, ${found.builder}
                    iget-object v0, p0, ${lookup.data}
                    if-eqz v0, :none
                    iget-object v0, v0, ${lookup.id}
                    iget-object p0, p0, ${lookup.session}
                    if-eqz p0, :none
                    invoke-static { p0 }, ${lookup.cache}
                    move-result-object p0
                    invoke-virtual { p0, v0 }, ${lookup.byId}
                    move-result-object p0
                    return-object p0
                    :none
                    const/4 p0, 0x0
                    return-object p0
                """,
            )
        }
        followerCount.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $userType
                invoke-virtual { p0 }, $userType->${found.followerCount}()$INTEGER
                move-result-object p0
                return-object p0
            """,
        )
        username.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $userType
                invoke-virtual { p0 }, $userType->${found.username}()$STRING
                move-result-object p0
                return-object p0
            """,
        )
        found.followingCount?.let { getter ->
            followingCount.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, $userType
                    invoke-virtual { p0 }, $userType->$getter()$INTEGER
                    move-result-object p0
                    return-object p0
                """,
            )
        }
        found.isPrivate?.let { getter ->
            isPrivate.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, $userType
                    invoke-virtual { p0 }, $userType->$getter()$BOOLEAN
                    move-result-object p0
                    return-object p0
                """,
            )
        }
    }
}

internal fun BytecodePatchContext.followersStubs(): FollowersStubs {
    val extension = mutableClassDefBy(UNFOLLOWERS)
    fun stub(name: String, returns: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == listOf(OBJECT)
    } ?: refuse("$UNFOLLOWERS has no static $returns $name($OBJECT)")

    return FollowersStubs(
        extension = extension,
        userType = USER,
        listHasMore = stub("listHasMore", "Ljava/lang/Boolean;"),
        listOwner = stub("listOwner", OBJECT),
        followerCount = stub("followerCount", INTEGER),
        username = stub("username", STRING),
        followingCount = stub("followingCount", INTEGER),
        isPrivate = stub("isPrivate", BOOLEAN),
    )
}
