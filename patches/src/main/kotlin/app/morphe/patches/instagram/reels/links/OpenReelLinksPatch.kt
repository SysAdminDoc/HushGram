/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.links

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.direct.reels.viewerChatPatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.sound.VIEWER_CONFIG
import app.morphe.patches.instagram.reels.sound.VIEWER_SOURCE
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

private const val PATCH = "Open reel links on that reel"
internal const val REEL_LINKS = "$EXTENSION_PACKAGE/reels/ReelLinks;"
internal const val REEL_LINKS_SKIP = "$REEL_LINKS->skipsCachedReels(Ljava/lang/Object;Ljava/lang/Object;)I"
internal const val REEL_LINKS_HOLD =
    "$REEL_LINKS->holdsReels(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;IIIII)I"
internal const val REEL_LINKS_IN = "$REEL_LINKS->linkedReelIn(Ljava/lang/Object;)V"
internal const val REEL_LINKS_COMMENT = "$REEL_LINKS->sharedCommentOpened(Ljava/lang/String;)V"
internal const val REEL_LINKS_SHARER = "$REEL_LINKS->hidesLinkSharer()Z"
internal const val REEL_LINKS_PLACE = "$REEL_LINKS->opensSharedComment(Ljava/lang/Object;)I"

/**
 * The line Instagram logs in the Reels viewer's handler for the reels it loaded, the one that places
 * them and then opens the first one's comments on the comment the viewer was opened on (0ODQ on
 * 460's 386614099). The build keeps it.
 */
internal const val LOADED_REELS = "Should scroll to the item since it is present, modified in D46540694"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * The path of the request Instagram sends as a reel or post opened from someone's link loads (#935).
 * It hands the server the link's share id (igshid) and the media's id, and the answer is the
 * sharer's card with a Follow button, which the Reels viewer shows over the reel. ShortUrlFeedFragment
 * asks the same for a post's short link. The build keeps it.
 */
internal const val SHARER_LOOKUP = "discover/external_link_sharing_user_info/"

/**
 * The query parameters a tap on a comment shared in a chat reads from the comment's link, the
 * comment and then what it was on, and the type that opens a Reels viewer. The build keeps them.
 */
internal const val COMMENT_ID = "comment_id"
internal const val COMMENT_MEDIA_TYPE = "media_type"
internal const val COMMENT_ON_REEL = "clips"
private const val QUERY_PARAMETER = "Landroid/net/Uri;->getQueryParameter(Ljava/lang/String;)Ljava/lang/String;"

/**
 * The MobileConfig flag Instagram's Reels viewer reads as it builds the controller playing reels it
 * kept on the phone, whether the kept reels are off for the sync flow, a few instructions before the
 * config's check for turning the controller off (07NO.A1K on 456's 386214574). 456 dropped the
 * controller's getUiState trace the check was found by, and the method loads no string at all.
 */
// 460 moved it from 459's 0x81032f00080c20.
internal const val FLASH_SYNC_FLAG = 0x81032800080bcfL

/** How far before the config's flag read the sync flow's flag is loaded: its load, a cast, the read, its result and check. */
private const val FLASH_SYNC_REACH = 6

/**
 * The line Instagram logs as a chunk of reels from the network goes into a viewer, a little before
 * the call adding it, which ends the method. The build keeps it.
 */
internal const val CHUNK_ADDED = "Add to UI"

/**
 * The name the viewer's adapter logs as it inserts reels at a position, which is how a link's viewer
 * puts the linked reel in (08YO.A0S on 456's 386214574). 456 dropped the insertClipsItemsAtPosition
 * trace it was found by.
 */
internal const val ITEMS_INSERTED = "insertItems()"

/** The call adding a chunk: the head item, the reels and five flags (first page, refreshing, loading, more pages, forward). */
private val CHUNK_PARAMETERS = listOf("Ljava/util/List;", "Z", "Z", "Z", "Z", "Z")

/** The adapter's insert: the reels, then the position. */
private val INSERT_PARAMETERS = listOf("Ljava/util/List;", "I")

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Opens a reel link on the reel it points to (#606).
 *
 * As a Reels viewer is set up, Instagram builds a controller that fills it from reels it kept on the
 * phone, so something plays at once. For a viewer opened from a link it puts those kept reels ahead
 * of the linked one, which shows as a blank placeholder while it loads, so a different reel plays
 * first and the linked one turns up a swipe or two down. The viewer's config has a flag that skips
 * the controller, which Instagram checks just before building it. The patch ORs the extension's
 * answer for the viewer's source into that check: a yes for a link source skips the controller and
 * the viewer opens on the linked reel. Every other source keeps Instagram's own.
 *
 * When Instagram is already running, a chunk of reels the viewer asked for alongside the linked one
 * usually lands first, and the linked reel then goes in at the reel on screen or one past it with
 * no scroll. So the patch also asks the extension before the call adding each chunk, where a yes
 * returns instead (the extension adds the chunk later with the same arguments), and tells it as the
 * adapter's insert starts, which for a link's viewer is the linked reel going in.
 *
 * A comment shared in a chat is a link too (#662): tapping one on a reel opens a viewer from the chat
 * with only the reel's id, built with the kept reels in front like a link's, and the same chunk can
 * land first. The patch tells the extension as the tap reads what the comment was on, and the next
 * chat viewer skips the kept reels and holds its chunks like a link's. In a chat with a Blend that
 * viewer can open as the Blend's, still holding the chat (#804), so the check also hands over the
 * config, which the extension reads through [viewerChatPatch]'s bridges.
 *
 * The shared comment's viewer is meant to open the comment as well (#1147, #1123): its config names
 * the comment, and the handler for the reels it loaded opens the first one's comments on it, but only
 * when it places them by scrolling there. A chat's viewer already showing a reel puts them after it
 * instead (an Instagram test), so the comment never opened. The patch asks the extension right after
 * that check reads the config, and a yes for a shared comment's viewer makes it scroll.
 *
 * A link someone shared carries their share id, and as the reel opens Instagram asks the server who
 * that is ([SHARER_LOOKUP]) to show their card with a Follow button over it (#935). The patch asks
 * the extension right before the request is sent, and a yes jumps past the send, so no answer comes
 * and no card shows.
 *
 * Found and checked before anything changes: a build that differs stops the patch naming what it
 * couldn't find.
 */
@Suppress("unused")
val openReelLinksPatch = bytecodePatch(
    name = "Open reel links on that reel",
    description = "A reel link opens on the reel it points to, instead of another reel Instagram kept on your " +
        "phone playing first. Starts on. Turn it off in HushGram settings > Reels. The Hide who shared a link " +
        "switch beside it starts off and drops the card naming whoever sent you the link.",
    default = true,
) {
    category("Fixes")
    dependsOn(settingsPatch, instagramExtensionPatch, viewerChatPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("reelLinks")
        val links = findReelLinksSite()
        val chunk = findReelChunkSite()
        val insert = findLinkInsertSite(chunk.adapter)
        val comment = findSharedCommentSite()
        val place = findLoadedReelsPlaceSite()
        val sharer = findSharerLookupSite()
        applyReelLinks(links)
        applyReelChunk(chunk)
        applyLinkInsert(insert)
        applyLoadedReelsPlace(place)
        applySharedComment(comment)
        applySharerLookup(sharer)
        enableStatus("reelLinks")
    }
}

/**
 * The method setting up the viewer's kept-reels controller, the index of the config's check (the
 * `if-nez` reading the flag), the registers holding the flag and the config, the config's source
 * field, and a local the hook borrows there.
 */
internal class ReelLinksSite(
    val method: Method,
    val index: Int,
    val flag: Int,
    val config: Int,
    val source: FieldReference,
    val scratch: Int,
)

internal fun BytecodePatchContext.findReelLinksSite(): ReelLinksSite {
    val methods = classesLoading(FLASH_SYNC_FLAG).flatMap { it.methods }.filter { it.syncFlagLoads().isNotEmpty() }
    // The config's boolean flag, checked by an if-nez right after the sync flow flag's own if-nez.
    val sites = methods.flatMap { method ->
        val code = method.code()
        val loads = method.syncFlagLoads()
        code.indices.filter { at ->
            val read = code[at]
            val field = (read as? ReferenceInstruction)?.reference as? FieldReference
            val check = code.getOrNull(at + 1)
            read.opcode == Opcode.IGET_BOOLEAN && field?.definingClass == VIEWER_CONFIG && field.type == "Z" &&
                check?.opcode == Opcode.IF_NEZ && (check as OneRegisterInstruction).registerA == (read as TwoRegisterInstruction).registerA &&
                code.getOrNull(at - 1)?.opcode == Opcode.IF_NEZ && loads.any { it in at - FLASH_SYNC_REACH until at }
        }.map { method to it }
    }
    val (method, read) = sites.singleOrNull()
        ?: refuse("expected one $VIEWER_CONFIG flag checked right after flag ${FLASH_SYNC_FLAG.toString(16)}, found ${sites.size}")
    val where = "${method.definingClass}->${method.name}"
    val index = read + 1
    if (index in method.jumpTargets()) refuse("something in $where jumps to the config's check")
    val code = method.code()
    val flag = (code[read] as TwoRegisterInstruction).registerA
    val config = (code[read] as TwoRegisterInstruction).registerB
    // or-int/2addr and iget-object name four-bit registers.
    if (flag > 15 || config > 15) refuse("$where checks the config's flag in v$flag of v$config, past v15")

    val configClass = classDefByOrNull(VIEWER_CONFIG) ?: refuse("Instagram has no $VIEWER_CONFIG")
    val sources = configClass.fields.filter { it.type == VIEWER_SOURCE && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val source = sources.singleOrNull() ?: refuse("expected one $VIEWER_SOURCE field in $VIEWER_CONFIG, found ${sources.size}")
    if (!AccessFlags.PUBLIC.isSet(source.accessFlags) || !AccessFlags.PUBLIC.isSet(configClass.accessFlags)) {
        refuse("$VIEWER_CONFIG->${source.name} can't be read from $where")
    }
    val scratch = method.freeLocalsAt(PATCH, index, 1, except = listOf(flag, config)).single()
    return ReelLinksSite(method, index, flag, config, ImmutableFieldReference(VIEWER_CONFIG, source.name, VIEWER_SOURCE), scratch)
}

/**
 * In front of the config's check: read the viewer's source and OR [REEL_LINKS_SKIP]'s answer for it
 * and the config into the flag, so a yes takes the branch Instagram takes when the config turns the
 * controller off.
 */
internal fun BytecodePatchContext.applyReelLinks(site: ReelLinksSite) {
    val s = site.scratch
    mutable(site.method).addInstructions(
        site.index,
        """
            iget-object v$s, v${site.config}, ${site.source}
            invoke-static { v$s, v${site.config} }, $REEL_LINKS_SKIP
            move-result v$s
            or-int/2addr v${site.flag}, v$s
        """,
    )
}

/**
 * The method handing a chunk of reels to the viewer, the index of the call adding it (a range call
 * the method returns right after), the call's first register (the adapter, then the head item, the
 * reels and the five flags), the adapter's class, and a local the hook borrows there.
 */
internal class ReelChunkSite(
    val method: Method,
    val index: Int,
    val first: Int,
    val adapter: String,
    val scratch: Int,
)

internal fun BytecodePatchContext.findReelChunkSite(): ReelChunkSite {
    val methods = classesLoadingString(CHUNK_ADDED).flatMap { it.methods }.filter { loadsString(it, CHUNK_ADDED) }
    val sites = methods.flatMap { method ->
        val code = method.code()
        code.indices.filter { at ->
            val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
            code[at].opcode == Opcode.INVOKE_VIRTUAL_RANGE && call != null && call.addsAChunk() &&
                code.getOrNull(at + 1)?.opcode == Opcode.RETURN_VOID
        }.map { method to it }
    }
    val (method, index) = sites.singleOrNull()
        ?: refuse("expected one call adding a chunk of reels, then a return, in a method logging \"$CHUNK_ADDED\", found ${sites.size}")
    val where = "${method.definingClass}->${method.name}"
    if (index in method.jumpTargets()) refuse("something in $where jumps to the call adding the chunk")
    val call = method.code()[index] as RegisterRangeInstruction
    val first = call.startRegister
    val arguments = (first until first + call.registerCount).toList()
    val scratch = method.freeLocalsAt(PATCH, index, 1, except = arguments).single()
    return ReelChunkSite(method, index, first, ((call as ReferenceInstruction).reference as MethodReference).definingClass, scratch)
}

/**
 * In front of the call adding the chunk: ask [REEL_LINKS_HOLD] with the call's own registers, and
 * return when it holds the chunk. A no goes on to Instagram's call.
 */
internal fun BytecodePatchContext.applyReelChunk(site: ReelChunkSite) {
    val method = mutable(site.method)
    val s = site.scratch
    method.addInstructionsWithLabels(
        site.index,
        """
            invoke-static/range { v${site.first} .. v${site.first + 7} }, $REEL_LINKS_HOLD
            move-result v$s
            if-eqz v$s, :add
            return-void
        """,
        ExternalLabel("add", method.getInstruction(site.index)),
    )
}

/** The adapter's method inserting reels at a position, which it marks by loading [ITEMS_INSERTED]. */
internal fun BytecodePatchContext.findLinkInsertSite(adapter: String): Method {
    val type = classDefByOrNull(adapter) ?: refuse("Instagram has no $adapter")
    val inserts = type.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == INSERT_PARAMETERS && loadsString(it, ITEMS_INSERTED)
    }
    val method = inserts.singleOrNull()
        ?: refuse("expected one $adapter method inserting reels at a position (\"$ITEMS_INSERTED\"), found ${inserts.size}")
    if (0 in method.jumpTargets()) refuse("something in $adapter->${method.name} jumps to its first instruction")
    return method
}

/** At the top of the adapter's insert, while its first parameter register still holds the adapter: tell [REEL_LINKS_IN]. */
internal fun BytecodePatchContext.applyLinkInsert(method: Method) {
    val self = method.selfRegister()
    mutable(method).addInstructions(0, "invoke-static/range { v$self .. v$self }, $REEL_LINKS_IN")
}

/**
 * The method handling a tap on a comment shared in a chat, the index right after it reads what the
 * comment was on (where it next compares that with [COMMENT_ON_REEL], or first with another type),
 * and the register holding it.
 */
internal class SharedCommentSite(val method: Method, val index: Int, val type: Int)

/**
 * How many other types the tap may compare what the comment was on with before [COMMENT_ON_REEL]:
 * 459 compares it with "glimmer" first, keeping the answer for later, where 458 went straight to it.
 */
private const val OTHER_COMMENT_TYPES = 2

private const val STRING_EQUALS = "Ljava/lang/String;->equals(Ljava/lang/Object;)Z"

internal fun BytecodePatchContext.findSharedCommentSite(): SharedCommentSite {
    val methods = classesLoadingString(COMMENT_ID).flatMap { it.methods }
        .filter { loadsString(it, COMMENT_ID) && loadsString(it, COMMENT_MEDIA_TYPE) }
    // const-string "media_type", getQueryParameter, move-result-object, then the comparisons with "clips".
    val sites = methods.flatMap { method ->
        val code = method.code()
        code.indices.filter { at ->
            stringLoadedAt(code, at) == COMMENT_MEDIA_TYPE &&
                (code.getOrNull(at + 1) as? ReferenceInstruction)?.reference?.toString() == QUERY_PARAMETER &&
                code.getOrNull(at + 2)?.opcode == Opcode.MOVE_RESULT_OBJECT &&
                comparesWithReel(code, at + 3, (code[at + 2] as OneRegisterInstruction).registerA)
        }.map { method to it + 3 }
    }
    val (method, index) = sites.singleOrNull()
        ?: refuse("expected one tap reading \"$COMMENT_MEDIA_TYPE\" of a shared comment, then comparing it to \"$COMMENT_ON_REEL\", found ${sites.size}")
    if (index in method.jumpTargets()) refuse("something in ${method.definingClass}->${method.name} jumps to the comparison with \"$COMMENT_ON_REEL\"")
    val type = (method.code()[index - 1] as OneRegisterInstruction).registerA
    return SharedCommentSite(method, index, type)
}

/**
 * Whether [code] from [from] on compares [type] with [COMMENT_ON_REEL] through String.equals, after at
 * most [OTHER_COMMENT_TYPES] comparisons with other types whose answers go to other registers, so
 * nothing in between writes [type], branches or calls anything else.
 */
private fun comparesWithReel(code: List<Instruction>, from: Int, type: Int): Boolean {
    var at = from
    repeat(OTHER_COMMENT_TYPES + 1) {
        val load = code.getOrNull(at) ?: return false
        if (load.opcode != Opcode.CONST_STRING && load.opcode != Opcode.CONST_STRING_JUMBO) return false
        val text = ((load as ReferenceInstruction).reference as StringReference).string
        val loaded = (load as OneRegisterInstruction).registerA
        val compare = code.getOrNull(at + 1) as? FiveRegisterInstruction ?: return false
        if (loaded == type || (compare as ReferenceInstruction).reference.toString() != STRING_EQUALS ||
            compare.registerCount != 2 || compare.registerC != loaded || compare.registerD != type
        ) {
            return false
        }
        if (text == COMMENT_ON_REEL) return true
        val answer = code.getOrNull(at + 2) ?: return false
        if (answer.opcode != Opcode.MOVE_RESULT || (answer as OneRegisterInstruction).registerA == type) return false
        at += 3
    }
    return false
}

/** Right after the tap reads what the shared comment was on: tell [REEL_LINKS_COMMENT] with it. */
internal fun BytecodePatchContext.applySharedComment(site: SharedCommentSite) {
    mutable(site.method).addInstructions(site.index, "invoke-static/range { v${site.type} .. v${site.type} }, $REEL_LINKS_COMMENT")
}

/**
 * The viewer's check whether reels it loaded go after the ones it shows (0ALh.A05 on 460's
 * 386614099), the index right after it reads the viewer's config, the config's register, and a
 * local the hook borrows there.
 */
internal class LoadedReelsPlaceSite(val method: Method, val index: Int, val config: Int, val scratch: Int)

/**
 * The handler logging [LOADED_REELS] asks static methods taking just one object of their own class
 * and answering a boolean. One of them, of the viewer's controller, is whether to put the reels it
 * loaded after the ones shown: it reads the config first, through the controller, casts it to
 * [VIEWER_CONFIG], and asks a static test of the config and a test of the session ([placesAfter]).
 */
internal fun BytecodePatchContext.findLoadedReelsPlaceSite(): LoadedReelsPlaceSite {
    val handlers = classesLoadingString(LOADED_REELS).flatMap { it.methods }.filter { loadsString(it, LOADED_REELS) }
    val asked = handlers.flatMap { method ->
        method.code().filter { it.opcode == Opcode.INVOKE_STATIC }.mapNotNull { (it as ReferenceInstruction).reference as? MethodReference }
            .filter { it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(it.definingClass) }
    }.distinctBy { it.toString() }
    val checks = asked.mapNotNull { check ->
        classDefByOrNull(check.definingClass)?.methods?.singleOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.name == check.name && it.returnType == "Z" &&
                it.parameterTypes.map(Any::toString) == listOf(check.definingClass)
        }
    }.filter(::placesAfter)
    val method = checks.singleOrNull()
        ?: refuse("expected one static check of the controller in the handler logging \"$LOADED_REELS\" that reads " +
            "the viewer's config and session, found ${checks.size} of ${asked.size} asked")
    val where = "${method.definingClass}->${method.name}"
    val code = method.code()
    val cast = code.indexOfFirst { it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.toString() == VIEWER_CONFIG }
    if (cast < 0) refuse("$where doesn't read the viewer's $VIEWER_CONFIG")
    val index = cast + 1
    if (index in method.jumpTargets()) refuse("something in $where jumps past its read of the config")
    val config = (code[cast] as OneRegisterInstruction).registerA
    // invoke-static and const/4 name four-bit registers.
    if (config > 15) refuse("$where reads the config into v$config, past v15")
    val scratch = method.freeLocalsAt(PATCH, index, 1, except = listOf(config)).single()
    return LoadedReelsPlaceSite(method, index, config, scratch)
}

/**
 * Whether [method] reads like the controller's check: it casts something to [VIEWER_CONFIG], and
 * asks a static test taking just the config and an instance test taking just the session.
 */
internal fun placesAfter(method: Method): Boolean {
    val code = method.implementation?.instructions?.toList() ?: return false
    val calls = code.mapNotNull { instruction ->
        ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let { instruction.opcode to it }
    }
    fun asks(opcodes: Set<Opcode>, takes: String) = calls.any { (opcode, called) ->
        opcode in opcodes && called.returnType == "Z" && called.parameterTypes.map(Any::toString) == listOf(takes)
    }
    return code.any { it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.toString() == VIEWER_CONFIG } &&
        asks(setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE), VIEWER_CONFIG) &&
        asks(setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE), USER_SESSION)
}

/**
 * Right after the check reads the config: ask [REEL_LINKS_PLACE] with it, and on a yes answer no, so
 * the reels it loaded are placed by scrolling to the first, which opens the comment it names.
 */
internal fun BytecodePatchContext.applyLoadedReelsPlace(site: LoadedReelsPlaceSite) {
    val method = mutable(site.method)
    val s = site.scratch
    method.addInstructionsWithLabels(
        site.index,
        """
            invoke-static { v${site.config} }, $REEL_LINKS_PLACE
            move-result v$s
            if-eqz v$s, :instagram
            const/4 v$s, 0x0
            return v$s
        """,
        ExternalLabel("instagram", method.getInstruction(site.index)),
    )
}

/**
 * The method building the request to [SHARER_LOOKUP], the index of the literal loaded for the call
 * sending it (the request's trace marker, right before that call), the literal's register, and the
 * index of the call.
 */
internal class SharerLookupSite(val method: Method, val marker: Int, val register: Int, val send: Int)

/**
 * The request's path, then its parameters and callback, then a static `(request, marker)V` call
 * sending it, with the marker loaded right before. 0Z0M.A00 on 386314341 is the lookup alone, while
 * 386314340 builds it in one case of a merged lambda's invoke, so the hook skips the send and never
 * returns from the method.
 */
internal fun BytecodePatchContext.findSharerLookupSite(): SharerLookupSite {
    val methods = classesLoadingString(SHARER_LOOKUP).flatMap { it.methods }.filter { loadsString(it, SHARER_LOOKUP) }
    val sites = methods.flatMap { method ->
        val code = method.code()
        code.indices.filter { stringLoadedAt(code, it) == SHARER_LOOKUP }.mapNotNull { sendAfter(code, it) }.map { method to it }
    }
    val (method, send) = sites.singleOrNull()
        ?: refuse("expected one request to \"$SHARER_LOOKUP\" sent by a static (request, marker)V call, found ${sites.size}")
    val where = "${method.definingClass}->${method.name}"
    val marker = send - 1
    val jumps = method.jumpTargets()
    if (marker in jumps || send in jumps) refuse("something in $where jumps to the send of \"$SHARER_LOOKUP\"")
    val code = method.code()
    val register = (code[marker] as OneRegisterInstruction).registerA
    // A yes lands on what follows the send with the hook's answer in the marker's register, so that has
    // to end the method or load something new into that register. In 460's merged lambda a goto takes it to
    // the shared end first (0UuW.invoke on 386614099).
    val next = code.getOrNull(pastGotos(method, send + 1)) ?: refuse("$where ends with the send of \"$SHARER_LOOKUP\"")
    val ends = next.opcode == Opcode.RETURN_VOID ||
        (next.opcode == Opcode.SGET_OBJECT && (next as OneRegisterInstruction).registerA == register)
    if (!ends) refuse("$where goes on past the send of \"$SHARER_LOOKUP\" with ${next.opcode.name}, not a return or a new v$register") // opcode-name-ok
    return SharerLookupSite(method, marker, register, send)
}

/** Where [method] goes on from [at]: [at] itself, or what the gotos it starts with lead to. */
private fun pastGotos(method: Method, at: Int): Int {
    val flow = ControlFlow.of(method)
    var here = at
    val passed = mutableSetOf<Int>()
    while (flow.instructions.getOrNull(here)?.opcode in GOTOS && passed.add(here)) here = flow.normal[here].single()
    return here
}

private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

/** The first static `(object, int)V` call after [from], when the instruction before it loads its int. */
private fun sendAfter(code: List<Instruction>, from: Int): Int? {
    val send = (from + 1 until code.size).firstOrNull { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        code[at].opcode == Opcode.INVOKE_STATIC && call != null && call.returnType == "V" &&
            call.parameterTypes.map(Any::toString).let { it.size == 2 && it[0].startsWith("L") && it[1] == "I" }
    } ?: return null
    val call = code[send] as FiveRegisterInstruction
    val marker = code.getOrNull(send - 1) as? NarrowLiteralInstruction ?: return null
    return send.takeIf { call.registerCount == 2 && (marker as OneRegisterInstruction).registerA == call.registerD }
}

/**
 * In front of the marker's load: ask [REEL_LINKS_SHARER], and on a yes jump past the call sending the
 * request, so it's built but never sent and no card comes back. The marker's register is free there,
 * since the marker is loaded into it next.
 */
internal fun BytecodePatchContext.applySharerLookup(site: SharerLookupSite) {
    val method = mutable(site.method)
    val register = site.register
    method.addInstructionsWithLabels(
        site.marker,
        """
            invoke-static { }, $REEL_LINKS_SHARER
            move-result v$register
            if-nez v$register, :sent
        """,
        ExternalLabel("sent", method.getInstruction(site.send + 1)),
    )
}

/** The register holding `this` as an instance method starts: the first of its parameter registers. */
internal fun Method.selfRegister(): Int {
    val parameters = parameterTypes.map { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }.sum()
    return implementation!!.registerCount - 1 - parameters
}

private fun MethodReference.addsAChunk(): Boolean {
    val parameters = parameterTypes.map(Any::toString)
    return returnType == "V" && parameters.size == 7 && parameters[0].startsWith("L") && parameters.drop(1) == CHUNK_PARAMETERS
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

/** Where this method loads [FLASH_SYNC_FLAG]. */
private fun Method.syncFlagLoads(): List<Int> {
    val code = code()
    return code.indices.filter {
        code[it].opcode == Opcode.CONST_WIDE && (code[it] as WideLiteralInstruction).wideLiteral == FLASH_SYNC_FLAG
    }
}
