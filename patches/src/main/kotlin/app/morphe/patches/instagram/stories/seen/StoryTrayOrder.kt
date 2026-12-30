/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.seen

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.cloneMutable
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCallingInto
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.stories.tray.WATCHED_TRAY_REFRESH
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import app.morphe.patches.instagram.misc.extension.modelUser

internal const val STORY_TRAY_ORDER = "$EXTENSION_PACKAGE/stories/StoryTrayOrder;"
internal const val TRAY_ORDER = "$STORY_TRAY_ORDER->order(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;"
internal const val TRAY_RESPONDED = "$STORY_TRAY_ORDER->responded(Ljava/lang/Object;)V"

/** What the method taking in a tray response logs (see [TrayResponse]). */
internal const val TRAY_RESPONSE_LOG = "ReelTrayManager.onReelTrayResponseReady - useCache: "

/** What a tray request's text starts with, the reason for the fetch right behind it. */
internal const val TRAY_REQUEST_TEXT = "Request{mReason="

private const val JAVA_LIST = "Ljava/util/List;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private val TRAY_USER: String get() = modelUser
private const val TRAY_STRING = "Ljava/lang/String;"
private val TRAY_KINDS = setOf("USER_REEL", "EMPTY_STORY_STATE_REEL", "ADS_REEL")

/** What the store's list for Home's top story row logs when the store has no reels. */
private const val MAIN_TRAY_EMPTY = "main feed tray reels is empty"

private fun refuseTray(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * One of the reel store's methods that hands out the tray's reels: [lister], taking [parameters]
 * and returning [returns], a [JAVA_LIST] or from 460 for the feed's stories unit an [ARRAY_LIST]. It
 * has one return, [at], of the list in register [result], after the monitor-exit that lets go of the
 * store (register [self] is the store).
 */
internal class TraySite(
    val lister: String,
    val parameters: List<String>,
    val returns: String,
    val at: Int,
    val result: Int,
    val self: Int,
    /** The monitor-exit before the return. Another patch's hook calls can sit between it and the return. */
    val exit: Int = at - 1,
)

/**
 * What ordering Home's story tray works on, found before anything changes.
 *
 * [sites] are the methods of the reel store [store] whose lists get ordered: the one Home's top
 * story row, the main feed and the story viewer read, then the one the stories unit inside the
 * feed reads. [seenCheck] is the reel's own check (on [reelClass]) that the account has seen it, the
 * one the store's sort uses, and [sessionField] is the store's field holding the account.
 * [isSeen] is the extension's stub that makes the check.
 */
internal class StoryTrayTargets(
    val store: String,
    val sites: List<TraySite>,
    val reelClass: String,
    val seenCheck: String,
    val sessionField: String,
    internal val isSeen: MutableMethod,
    val identity: TrayIdentity,
    /** Only for the tray's own hook. */
    val response: TrayResponse?,
    /** Where Home's top story row draws itself from the store's own copy of the row, past both [sites]. */
    val reads: List<TrayRead> = emptyList(),
    /** The extension class holding the hook and the [isSeen] stub, and the hook this patch calls. */
    val extension: String = STORY_TRAY_ORDER,
    val hook: String = TRAY_ORDER,
)

/**
 * Where a tray response goes into the store: in [method] of the tray manager [manager], taking
 * [parameters], the store's call at instruction [at], with register [request] holding the request it
 * was fetched for. The request's text says why it was fetched, which is what decides whether the row
 * starts over, since Instagram also fetches a tray when you come back from a longer watch (#377). The
 * hook goes before the call: the store hands Home the new tray on its way through, and told after,
 * Home drew a reloaded row from the old places (#241).
 */
internal class TrayResponse(
    val manager: String,
    val method: String,
    val parameters: List<String>,
    val at: Int,
    val request: Int,
)

/**
 * A read of the store's own copy of the row by Home's story row controller (see [rowReads]): in
 * [method] of [owner], taking [parameters], the call at [at] with the store in register [store], whose
 * ArrayList the move-result-object right after takes into register [result].
 */
internal class TrayRead(
    val owner: String,
    val method: String,
    val parameters: List<String>,
    val at: Int,
    val store: Int,
    val result: Int,
)

/** The actual store Reel's kind and public owner/ID readers, independent of the response parser model. */
internal class TrayIdentity(
    val kind: FieldReference,
    val owner: MethodReference,
    val userId: MethodReference,
    val sessionId: MethodReference,
    val reelId: MethodReference,
)

/**
 * The part of a seen stub that tells an ordinary story from the row's other tiles, for a reel already
 * cast to its class in p1, with v0 to v2 free. An ordinary story is a USER_REEL, or a reel with no
 * kind or one Instagram doesn't know (UNRECOGNIZED) whose id is its account's user ID: a story the
 * server injects into the row past its divider can come that way (#1271). A highlight rewind
 * (highlightRewind:<pk>), the add_to_story entry and anything else jump to :pinned. Falls through
 * with the account's user ID in v1, not empty.
 */
internal fun ordinaryReelSmali(identity: TrayIdentity): String =
    """
        iget-object v0, p1, ${identity.kind}
        const/4 v2, 0x1
        if-eqz v0, :reelId
        invoke-virtual { v0 }, Ljava/lang/Enum;->name()Ljava/lang/String;
        move-result-object v0
        const-string v1, "USER_REEL"
        invoke-virtual { v1, v0 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
        move-result v1
        if-eqz v1, :unknownKind
        const/4 v2, 0x0
        goto :reelId
        :unknownKind
        const-string v1, "UNRECOGNIZED"
        invoke-virtual { v1, v0 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
        move-result v0
        if-eqz v0, :pinned
        :reelId
        invoke-virtual { p1 }, ${identity.reelId}
        move-result-object v0
        if-eqz v0, :pinned
        invoke-virtual { v0 }, Ljava/lang/String;->isEmpty()Z
        move-result v1
        if-nez v1, :pinned
        const-string v1, "highlightRewind:"
        invoke-virtual { v0, v1 }, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
        move-result v1
        if-nez v1, :pinned
        const-string v1, "add_to_story"
        invoke-virtual { v1, v0 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
        move-result v1
        if-nez v1, :pinned
        invoke-virtual { p1 }, ${identity.owner}
        move-result-object v1
        if-eqz v1, :pinned
        invoke-virtual { v1 }, ${identity.userId}
        move-result-object v1
        if-eqz v1, :pinned
        if-eqz v2, :knownKind
        invoke-virtual { v1, v0 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
        move-result v0
        if-eqz v0, :pinned
        :knownKind
        invoke-virtual { v1 }, Ljava/lang/String;->isEmpty()Z
        move-result v0
        if-nez v0, :pinned
    """.trimIndent()

private fun trayIdentity(reelType: String): TrayIdentity {
    val reel = classDefBy(reelType)
    fun Method.reader(result: String) = AccessFlags.PUBLIC.isSet(accessFlags) && !AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.isEmpty() && returnType == result && implementation != null
    val owner = reel.methods.singleOrNull { it.reader(TRAY_USER) }
        ?: refuseTray("expected one public owner getter on $reelType")
    val kind = reel.fields.filter { field ->
        if (AccessFlags.STATIC.isSet(field.accessFlags)) return@filter false
        val enum = classDefByOrNull(field.type) ?: return@filter false
        enum.superclass == "Ljava/lang/Enum;" && enum.methods.filter { it.name == "<clinit>" }.flatMap { method ->
            method.implementation?.instructions?.mapNotNull {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
            }.orEmpty()
        }.toSet().containsAll(TRAY_KINDS)
    }.singleOrNull() ?: refuseTray("expected one native reel-kind field on $reelType")
    if (!AccessFlags.PUBLIC.isSet(kind.accessFlags)) refuseTray("the native reel-kind field isn't public")
    val userId = userIdGetter(::refuseTray)
    val sessionId = classDefByOrNull(USER_SESSION)?.methods?.singleOrNull { it.name == "getUserId" && it.reader(TRAY_STRING) }
        ?: refuseTray("the session has no public getUserId")
    val reelId = reel.methods.singleOrNull { it.name == "getId" && it.reader(TRAY_STRING) }
        ?: refuseTray("the Reel has no public getId")
    return TrayIdentity(kind, owner, userId, sessionId, reelId)
}

/**
 * The User model's public id getter: the one String getter of its own whose code its hashCode runs
 * ([hashedIdGetters]), since a User hashes by its id. [refuse] says why when that isn't so.
 */
internal fun userIdGetter(refuse: (String) -> Nothing): Method {
    fun Method.reader(result: String) = AccessFlags.PUBLIC.isSet(accessFlags) && !AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.isEmpty() && returnType == result && implementation != null
    val user = classDefByOrNull(TRAY_USER) ?: refuse("the User model isn't present")
    val hash = user.methods.singleOrNull { it.name == "hashCode" && it.reader("I") }
        ?: refuse("the User model has no public hashCode")
    val id = hashedIdGetters(user.methods, hash).singleOrNull() ?: refuse("the User hash doesn't identify one ID getter")
    return user.methods.singleOrNull { it.name == id && it.reader(TRAY_STRING) }
        ?: refuse("the User ID getter isn't public")
}

/**
 * The names of the User model's String getters its [hash] reads the id through, out of [methods],
 * the model's own. Redex inlines the getter into hashCode, so it calls none: it's the getter whose
 * code is the reads hashCode runs before it hashes the String, opcode for opcode and field for
 * field. On every 460 build hashCode reads the holder's strong_id__, or another id field when that's
 * null, and A0D answers the same (LX/02ha.A0D reading LX/02fv's A7D and A7x on 386614099, LX/02mr's
 * on 386614098, LX/02ig's on 386614100).
 */
internal fun hashedIdGetters(methods: Iterable<Method>, hash: Method): List<String> {
    fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
    val code = hash.implementation?.instructions?.filter { it.opcode != Opcode.NOP } ?: emptyList()
    val hashed = code.indexOfFirst {
        (it.reference() as? MethodReference)?.let { called -> called.definingClass == TRAY_STRING && called.name == "hashCode" } == true
    }
    if (hashed <= 0) return emptyList()
    val reads = code.subList(0, hashed).map { it.opcode to it.reference() }
    return methods.filter { method ->
        val body = method.implementation?.instructions?.filter { it.opcode != Opcode.NOP }
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType == TRAY_STRING &&
            body != null && body.lastOrNull()?.opcode == Opcode.RETURN_OBJECT && body.dropLast(1).map { it.opcode to it.reference() } == reads
    }.map { it.name }.distinct()
}

/**
 * Finds the reel store's list for Home's feed adapter.
 *
 * Instagram keeps the tray's reels in a store. It has a private sort that splits a list of reels
 * into the ones the account hasn't seen and the ones it has, each half in its order, and puts the
 * unseen ones first, asking each reel [reelClass] one question taking the account, "seen?". The
 * store's method that takes the tray's ids and returns a list of reels is the one the feed adapter
 * calls: it runs that sort only when a server flag says to, so with the flag off the list keeps the
 * server's order. That method is public and synchronized, takes a list and returns a list, calls the
 * sort and a static filter of `(account, list)` in its own class, and has one return, after the
 * monitor-exit. Other methods of the store that take no list, or sort alone, don't have the shape.
 * From 460 it says it returns an ArrayList (04sh.A0Y on 386614099), with the same body.
 *
 * That list only feeds the stories unit inside the feed and a short preview. Home's top story row
 * (StoriesTrayControllerImpl), the main feed and the story viewer read the store through another of
 * its methods, which re-sorts the store by the server's ranking and hands out a copy of it: public
 * and synchronized, two booleans in and a list out, logging [MAIN_TRAY_EMPTY] when the store is
 * empty, with one return after the monitor-exit. Ordering only the first left the top row as the
 * server ranked it, watched rings mixed in with new ones (#241), so both are hooked. The row's
 * controller also draws the row from the store's own copy of it, past both lists ([rowReads], #1271).
 */
internal fun findStoryTray(
    reelClass: String,
    extension: String = STORY_TRAY_ORDER,
    hook: String = TRAY_ORDER,
): StoryTrayTargets {
    val found = classesCallingInto(reelClass).flatMap { classDef ->
        classDef.methods.mapNotNull { method -> trayLister(classDef.type, classDef.methods, reelClass, method)?.let { classDef to it } }
    }
    val (storeDef, tray) = found.singleOrNull()
        ?: refuseTray("expected one reel store method handing the tray's reels to Home's feed adapter, found ${found.size}")
    val main = storeDef.methods.mapNotNull(::mainTraySite)
    val top = main.singleOrNull()
        ?: refuseTray("expected one method of ${tray.store} handing Home's top story row its reels, found ${main.size}")
    // Only the tray's own hook keeps places in the row, so only it needs to hear of a response.
    val response = if (hook == TRAY_ORDER) trayResponse(tray.store) else null
    val topMethod = storeDef.methods.single { it.name == top.lister && it.parameterTypes.map(Any::toString) == top.parameters }
    return StoryTrayTargets(tray.store, listOf(top, tray.site), tray.reelClass, tray.seenCheck, tray.sessionField,
        trayStub(extension, hook), trayIdentity(tray.reelClass), response, rowReads(storeDef, topMethod), extension, hook)
}

/**
 * Where Home's top story row's controller (StoriesTrayControllerImpl, the one class tracing
 * [WATCHED_TRAY_REFRESH]) reads the store's own copy of the row: the store's public synchronized
 * method taking nothing and answering an ArrayList that the top row's list [top] calls too
 * (04sh.A0X on 386614099). It copies the store as the store last stood, without the two lists'
 * hooks. 460's controller draws the row from it as Home's view is made (04mU.A06) and, behind a
 * server flag, as the store takes in a tray read back from the phone (04mU.A0O), so those draws kept
 * Instagram's order: the listed accounts weren't first until another draw came through the top
 * row's list (#1271). Each read's answer goes through the hooks right after its move-result-object,
 * where nothing jumps.
 */
private fun rowReads(store: ClassDef, top: Method): List<TrayRead> {
    /** The name of the store's method taking nothing and answering an ArrayList this calls, or null. */
    fun Instruction.storeCopy(): String? {
        val call = trayCall() ?: return null
        val virtual = opcode == Opcode.INVOKE_VIRTUAL || opcode == Opcode.INVOKE_VIRTUAL_RANGE
        return call.name.takeIf { virtual && call.definingClass == store.type && call.parameterTypes.isEmpty() && call.returnType == ARRAY_LIST }
    }
    val copies = top.implementation!!.instructions.mapNotNull { it.storeCopy() }.distinct()
    val copy = copies.singleOrNull()
        ?: refuseTray("expected ${store.type}->${top.name} to read one copy of the store, found ${copies.size}")
    val copier = store.methods.singleOrNull { it.name == copy && it.parameterTypes.isEmpty() && it.returnType == ARRAY_LIST }
        ?: refuseTray("${store.type}->$copy, the store's copy, isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(copier.accessFlags) || AccessFlags.STATIC.isSet(copier.accessFlags) ||
        !AccessFlags.DECLARED_SYNCHRONIZED.isSet(copier.accessFlags)
    ) refuseTray("${store.type}->$copy isn't the store's public synchronized copy")

    val refreshes = classesLoadingString(WATCHED_TRAY_REFRESH).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, WATCHED_TRAY_REFRESH) }.map { classDef to it }
    }
    val controller = refreshes.singleOrNull()?.first
        ?: refuseTray("expected one method tracing \"$WATCHED_TRAY_REFRESH\", found ${refreshes.size}")
    val reads = controller.methods.flatMap { method ->
        val code = method.implementation?.instructions?.toList() ?: return@flatMap emptyList()
        val where = "${controller.type}->${method.name}"
        val at = code.indices.filter { code[it].storeCopy() == copy }
        val jumps = if (at.isEmpty()) emptySet() else method.jumpTargets()
        at.map { read ->
            val take = code.getOrNull(read + 1)
            if (take?.opcode != Opcode.MOVE_RESULT_OBJECT) refuseTray("$where doesn't take the store's copy right after reading it")
            val result = (take as OneRegisterInstruction).registerA
            val self = when (val call = code[read]) {
                is FiveRegisterInstruction -> call.registerC
                is RegisterRangeInstruction -> call.startRegister
                else -> refuseTray("can't read the store's register in $where")
            }
            if (result > 15 || self > 15 || result == self) refuseTray("$where keeps the store's copy where the hooks can't name it")
            if (read + 2 >= code.size || read + 2 in jumps) refuseTray("something jumps onto $where right after its read of the store's copy")
            TrayRead(controller.type, method.name, method.parameterTypes.map(Any::toString), read, self, result)
        }
    }
    if (reads.isEmpty()) refuseTray("${controller.type} never reads ${store.type}->$copy")
    return reads
}

/**
 * The [TrayResponse] of the reel store [store]: the method logging [TRAY_RESPONSE_LOG], whose first
 * parameter is the request, and its one call of the store that takes that request. The request's
 * own text has to name the reason, or there'd be nothing to read from it.
 */
private fun trayResponse(store: String): TrayResponse {
    val methods = classesLoadingString(TRAY_RESPONSE_LOG).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, TRAY_RESPONSE_LOG) }.map { classDef to it }
    }
    val (manager, method) = methods.singleOrNull()
        ?: refuseTray("expected one method taking in a tray response, found ${methods.size}")
    val where = "${manager.type}->${method.name}"
    val requestType = method.parameterTypes.firstOrNull()?.toString() ?: refuseTray("$where takes no tray request")
    if (classDefByOrNull(requestType)?.methods?.any { it.name == "toString" && loadsString(it, TRAY_REQUEST_TEXT) } != true) {
        refuseTray("the tray request $requestType doesn't name its reason in its text")
    }
    val code = method.implementation!!.instructions.toList()
    val calls = code.indices.filter { at ->
        val call = code[at].trayCall()
        call != null && call.definingClass == store && call.parameterTypes.any { it.toString() == requestType }
    }
    val at = calls.singleOrNull()
        ?: refuseTray("expected one call of $store taking the tray request in $where, found ${calls.size}")
    val request = code[at].argumentOfType(requestType) ?: refuseTray("can't read the tray request's register in $where")
    return TrayResponse(manager.type, method.name, method.parameterTypes.map(Any::toString), at, request)
}

/** The register this call hands its argument of [type] in, or null when it's no call of a kind that says. */
private fun Instruction.argumentOfType(type: String): Int? {
    val parameters = trayCall()?.parameterTypes?.map(Any::toString) ?: return null
    val receiver = if (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) 0 else 1
    val slot = receiver + parameters.take(parameters.indexOf(type)).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }
    return when (this) {
        is RegisterRangeInstruction -> startRegister + slot
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG)[slot]
        else -> null
    }
}

/** What [trayLister] finds in a method, before the extension's stub is looked up. */
private class TrayShape(
    val store: String,
    val site: TraySite,
    val reelClass: String,
    val seenCheck: String,
    val sessionField: String,
)

private fun trayLister(store: String, methods: Iterable<Method>, reelClass: String, method: Method): TrayShape? {
    if (AccessFlags.STATIC.isSet(method.accessFlags) || !AccessFlags.PUBLIC.isSet(method.accessFlags)) return null
    if (method.returnType !in setOf(JAVA_LIST, ARRAY_LIST) || method.parameterTypes.map(Any::toString) != listOf(JAVA_LIST)) return null
    val code = method.implementation?.instructions?.toList() ?: return null
    if (code.none { it.opcode == Opcode.MONITOR_ENTER }) return null
    val calls = code.mapNotNull { it.trayCall() }
    val sort = methods.filter { candidate ->
        !AccessFlags.STATIC.isSet(candidate.accessFlags) && candidate.returnType == ARRAY_LIST &&
            candidate.parameterTypes.map(Any::toString) == listOf(JAVA_LIST) &&
            calls.any { it.definingClass == store && it.name == candidate.name && it.parameterTypes.map(Any::toString) == listOf(JAVA_LIST) }
    }.singleOrNull() ?: return null
    val filter = calls.any {
        it.definingClass == store && it.returnType == ARRAY_LIST && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION, JAVA_LIST)
    }
    if (!filter) return null

    val sortCode = sort.implementation?.instructions?.toList() ?: return null
    val checks = sortCode.filter { it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
        .mapNotNull { it.trayCall() }
        .filter { it.definingClass == reelClass && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) }
        .map { it.name }.distinct()
    // Only a virtual call: the stub makes the same call with invoke-virtual.
    val seenCheck = checks.singleOrNull() ?: return null
    val session = sortCode.mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
        .filter { it.definingClass == store && it.type == USER_SESSION }.map { it.name }.distinct().singleOrNull() ?: return null

    val site = returnSite(method, code) ?: return null
    return TrayShape(store = store, site = site, reelClass = reelClass, seenCheck = seenCheck, sessionField = session)
}

/** The store's list for Home's top story row, the one that logs [MAIN_TRAY_EMPTY] (see [findStoryTray]). */
private fun mainTraySite(method: Method): TraySite? {
    if (AccessFlags.STATIC.isSet(method.accessFlags) || !AccessFlags.PUBLIC.isSet(method.accessFlags)) return null
    if (!AccessFlags.DECLARED_SYNCHRONIZED.isSet(method.accessFlags)) return null
    if (method.returnType != JAVA_LIST || method.parameterTypes.map(Any::toString) != listOf("Z", "Z")) return null
    val code = method.implementation?.instructions?.toList() ?: return null
    if (code.none { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == MAIN_TRAY_EMPTY }) return null
    return returnSite(method, code)
}

/**
 * [method]'s one return of a list, right after the monitor-exit that lets go of the store, or null.
 * Calls of the extension's story hooks (an invoke-static, its move-result-object and in a method
 * returning an ArrayList a check-cast, as the tray patches put them) may sit between the two, so the
 * patches find the site in either order.
 */
private fun returnSite(method: Method, code: List<Instruction>): TraySite? {
    val at = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }.singleOrNull() ?: return null
    var exit = at - 1
    val taken = if (method.returnType == ARRAY_LIST) listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST) else listOf(Opcode.MOVE_RESULT_OBJECT)
    while (exit >= taken.size && code.subList(exit - taken.size + 1, exit + 1).map { it.opcode } == taken && code[exit - taken.size].isStoryHook()) {
        exit -= taken.size + 1
    }
    if (exit < 0 || code[exit].opcode != Opcode.MONITOR_EXIT) return null
    val result = (code[at] as OneRegisterInstruction).registerA
    val self = method.implementation!!.registerCount - 1 - method.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
    // The monitor-exit lets go of the store itself, so its register still holds the store at the return.
    if ((code[exit] as OneRegisterInstruction).registerA != self) return null
    if (result > 15 || self > 15 || result == self) return null
    return TraySite(method.name, method.parameterTypes.map(Any::toString), method.returnType, at, result, self, exit)
}

/** Whether this is a static call into one of the extension's stories classes. */
private fun Instruction.isStoryHook(): Boolean {
    val call = trayCall() ?: return false
    return opcode == Opcode.INVOKE_STATIC && call.definingClass.startsWith("$EXTENSION_PACKAGE/stories/")
}

private fun Instruction.trayCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun trayStub(extension: String, hook: String): MutableMethod {
    val order = classDefByOrNull(extension)?.let { mutableClassDefBy(extension) }
        ?: refuseTray("$extension isn't in the extension")
    order.methods.singleOrNull {
        "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook.substringAfter("->") &&
            AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    } ?: refuseTray("$extension has no public static hook ${hook.substringAfter("->")}")
    return order.methods.singleOrNull {
        it.name == "seen" && it.returnType == "I" && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == listOf(OBJECT_TYPE, OBJECT_TYPE)
    } ?: refuseTray("$extension has no static I seen(${OBJECT_TYPE}${OBJECT_TYPE})")
}

/**
 * Hands each list the reel store gives out for the tray, just before it returns, to the extension,
 * which moves the reels the account has watched behind the ones it hasn't while views are held back
 * and watched stories are grayed (#241). The stub asks Instagram's own check. Where the method says it
 * returns an ArrayList the answer is cast to one: the hooks answer the list they were handed, or a new
 * ArrayList.
 */
internal fun orderStoryTray(found: StoryTrayTargets) {
    val store = mutableClassDefBy(found.store)
    val listers = found.sites.map { site ->
        site to store.methods.single {
            it.name == site.lister && it.parameterTypes.map(Any::toString) == site.parameters && it.returnType == site.returns
        }
    }
    val readers = found.reads.map { read ->
        read to mutableClassDefBy(read.owner).methods.single { it.name == read.method && it.parameterTypes.map(Any::toString) == read.parameters }
    }
    // Every site is checked before any changes, so a moved one leaves the store as it was.
    for ((site, lister) in listers) {
        val code = lister.implementation!!.instructions.toList()
        if (code.getOrNull(site.at)?.opcode != Opcode.RETURN_OBJECT || code.getOrNull(site.exit)?.opcode != Opcode.MONITOR_EXIT) {
            throw PatchException("$PATCH: ${found.store}->${site.lister} changed before its list was hooked")
        }
    }
    for ((read, method) in readers) {
        val code = method.implementation!!.instructions.toList()
        val take = code.getOrNull(read.at + 1)
        if (code.getOrNull(read.at)?.trayCall()?.definingClass != found.store || take?.opcode != Opcode.MOVE_RESULT_OBJECT ||
            (take as OneRegisterInstruction).registerA != read.result
        ) throw PatchException("$PATCH: ${read.owner}->${read.method} changed before its read of the store was hooked")
    }
    for ((site, lister) in listers) {
        // The sort goes right after the monitor-exit and any other hook right before the return, so
        // the sort runs first whichever patch is applied first.
        lister.addInstructionsAtControlFlowLabel(
            if (found.hook == TRAY_ORDER) site.exit + 1 else site.at,
            """
                invoke-static { v${site.result}, v${site.self} }, ${found.hook}
                move-result-object v${site.result}
                ${if (site.returns == ARRAY_LIST) "check-cast v${site.result}, $ARRAY_LIST" else ""}
            """,
        )
    }
    // The row's controller drawing from the store's own copy gets the same lists (#1271): the sort
    // right after the move-result-object and any other hook after the hooks already there, so the sort
    // runs first whichever patch is applied first. Later reads of one method go in first.
    for ((read, method) in readers.sortedByDescending { it.first.at }) {
        val code = method.implementation!!.instructions.toList()
        var at = read.at + 2
        if (found.hook != TRAY_ORDER) {
            while (code.getOrNull(at)?.isStoryHook() == true && code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT &&
                code.getOrNull(at + 2)?.opcode == Opcode.CHECK_CAST
            ) at += 3
        }
        method.addInstructions(
            at,
            """
                invoke-static { v${read.result}, v${read.store} }, ${found.hook}
                move-result-object v${read.result}
                check-cast v${read.result}, $ARRAY_LIST
            """,
        )
    }
    // A tray response is going into the store: what it was fetched for may start the row over (#377),
    // and it has to before the store hands Home the new tray (#241).
    found.response?.let { response ->
        mutableClassDefBy(response.manager).methods.single {
            it.name == response.method && it.parameterTypes.map(Any::toString) == response.parameters
        }.addInstructionsAtControlFlowLabel(
            response.at,
            "invoke-static/range { v${response.request} .. v${response.request} }, $TRAY_RESPONDED",
        )
    }
    // Three locals keep the owner/viewer IDs apart. Every path returns before the original stub.
    val state = found.isSeen.cloneMutable(additionalRegisters = (5 - found.isSeen.implementation!!.registerCount).coerceAtLeast(0))
    mutableClassDefBy(found.extension).methods.apply { remove(found.isSeen); add(state) }
    state.addInstructions(
        0,
        """
            instance-of v0, p0, ${found.store}
            if-eqz v0, :pinned
            instance-of v0, p1, ${found.reelClass}
            if-eqz v0, :pinned
            check-cast p0, ${found.store}
            iget-object p0, p0, ${found.store}->${found.sessionField}:$USER_SESSION
            if-eqz p0, :pinned
            check-cast p1, ${found.reelClass}
            ${ordinaryReelSmali(found.identity)}
            invoke-virtual { p0 }, ${found.identity.sessionId}
            move-result-object v2
            if-eqz v2, :pinned
            invoke-virtual { v2 }, Ljava/lang/String;->isEmpty()Z
            move-result v0
            if-nez v0, :pinned
            invoke-virtual { v1, v2 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
            move-result v0
            if-nez v0, :own
            invoke-virtual { p1, p0 }, ${found.reelClass}->${found.seenCheck}(${USER_SESSION})Z
            move-result v0
            return v0
            :own
            const/4 v0, -0x2
            return v0
            :pinned
            const/4 v0, -0x1
            return v0
        """,
    )
}
