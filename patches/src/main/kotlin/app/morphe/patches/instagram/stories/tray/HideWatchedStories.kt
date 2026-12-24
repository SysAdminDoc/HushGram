/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.seen.StoryTrayTargets
import app.morphe.patches.instagram.stories.seen.findStoryRings
import app.morphe.patches.instagram.stories.seen.findStoryTray
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val WATCHED_STORIES = "$EXTENSION_PACKAGE/stories/WatchedStories;"
internal const val WATCHED_HIDE = "$WATCHED_STORIES->hide(Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;"

/** What Home's stories tray controller traces as it hands its adapter the tray's reels. */
internal const val WATCHED_TRAY_REFRESH = "MainFeedReelTrayController.refreshStoriesTrayAdapter"

/** The story viewer's argument naming the reels it opened with, which its reload of the tray reads. */
internal const val WATCHED_VIEWER_SELECTED = "argSelectedReelIds"

/** A type only a live broadcast's model holds a field of. */
internal const val WATCHED_LIVE_MARK = "Lcom/instagram/api/schemas/IGLiveBroadcastExperimentsIntf;"

private const val WATCHED_PATCH = "Hide suggested stories"
private const val WATCHED_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val WATCHED_LIST = "Ljava/util/List;"
private const val WATCHED_OBJECT = "Ljava/lang/Object;"

private fun refuseWatched(detail: String): Nothing = throw PatchException("$WATCHED_PATCH: $detail")

/** One read of the tray's reels in the story viewer: the hook goes in at [at], on the list in register [list]. */
internal class WatchedTrayRead(val at: Int, val list: Int)

/**
 * What Hide stories you've watched works on (#940), found before anything changes.
 *
 * Home's stories tray controller [controller] hands its adapter every list of reels it shows
 * through its one static [push], taking [pushParameters] (the controller and the list, then from 460
 * a flag for the adapter), and keeps the account in [controllerSession]. The story viewer opened from the tray reloads the tray in [viewerMethod]:
 * one read of the reel store's list appends the reels it wasn't opened with, the other hands the
 * tray's adapter a fresh list, at [reads]. The viewer itself is in register [viewer] there, and its
 * account comes from [viewerSession]. [broadcast] is the reel's live broadcast, null for stories.
 */
internal class WatchedTraySites(
    val tray: StoryTrayTargets,
    val controller: String,
    val push: String,
    val pushParameters: List<String>,
    val controllerSession: FieldReference,
    val viewerMethod: String,
    val viewerParameters: List<String>,
    val reads: List<WatchedTrayRead>,
    val viewer: Int,
    val viewerSession: MethodReference,
    val broadcast: FieldReference,
)

private fun Instruction.watchedCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Method.watchedCode(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

private fun Method.watchedParameters(): List<String> = parameterTypes.map(Any::toString)

private fun Instruction.watchedRegisters(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

/**
 * Whether the list a move-result-object at [result] takes is handed to a call as an argument, the
 * first time a call names its register, rather than only asked about itself (its size, an item).
 */
private fun List<Instruction>.handsOn(result: Int): Boolean {
    val take = getOrNull(result)
    if (take?.opcode != Opcode.MOVE_RESULT_OBJECT) return false
    val list = (take as OneRegisterInstruction).registerA
    val use = drop(result + 1).firstOrNull { it.watchedCall() != null && list in it.watchedRegisters() } ?: return false
    val static = use.opcode == Opcode.INVOKE_STATIC || use.opcode == Opcode.INVOKE_STATIC_RANGE
    return list in use.watchedRegisters().drop(if (static) 0 else 1)
}

/**
 * Finds where Home's stories tray and the story viewer it opens get their reels, and what the
 * extension's stubs read to tell an account whose stories are all watched.
 *
 * The reel, its seen check and its identity readers are the ones Stories priority and View stories
 * anonymously find. The tray controller is the one class tracing [WATCHED_TRAY_REFRESH], and its
 * push is the static (controller, List) method that trace calls; 460's also takes a flag it hands
 * the adapter with the list (`LX/04mU;->A0N(LX/04mU;List;Z)V` on 386614099). The viewer's reload is the static
 * method of the story viewer holding [WATCHED_VIEWER_SELECTED] that reads the store's list for
 * Home's top row and hands each list it reads on to another call (the viewer's onCreate reads it
 * only to log). Each read's list goes past the extension right after its move-result-object,
 * where nothing jumps, with the viewer still in its parameter's register.
 */
internal fun BytecodePatchContext.findWatchedTray(): WatchedTraySites {
    val tray = findStoryTray(findStoryRings().reelClass, WATCHED_STORIES, WATCHED_HIDE)

    val refreshes = classesLoadingString(WATCHED_TRAY_REFRESH).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, WATCHED_TRAY_REFRESH) }.map { classDef to it }
    }
    val (controllerDef, refresh) = refreshes.singleOrNull()
        ?: refuseWatched("expected one method tracing \"$WATCHED_TRAY_REFRESH\", found ${refreshes.size}")
    val controller = controllerDef.type
    val pushShapes = listOf(listOf(controller, WATCHED_LIST), listOf(controller, WATCHED_LIST, "Z"))
    val pushes = refresh.watchedCode().filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        .mapNotNull { it.watchedCall() }
        .filter { it.definingClass == controller && it.returnType == "V" && it.parameterTypes.map(Any::toString) in pushShapes }
        .map { it.name to it.parameterTypes.map(Any::toString) }.distinct()
    val (pushName, pushShape) = pushes.singleOrNull()
        ?: refuseWatched("expected $controller->${refresh.name} to hand one static (controller, List) method the tray, found ${pushes.size}")
    val push = controllerDef.methods.singleOrNull {
        it.name == pushName && AccessFlags.STATIC.isSet(it.accessFlags) && it.watchedParameters() == pushShape && it.returnType == "V"
    } ?: refuseWatched("$controller->$pushName, which the tray's refresh calls, isn't in this build")
    if (push.implementation == null) refuseWatched("$controller->$pushName has no body")
    if (push.watchedCode().none { instruction ->
            val call = instruction.watchedCall()
            call != null && call.returnType == "V" && call.parameterTypes.map(Any::toString) == pushShape.drop(1)
        }
    ) refuseWatched("$controller->$pushName doesn't hand its list on")
    if (0 in push.jumpTargets()) refuseWatched("something jumps back to $controller->$pushName's first instruction")
    if (!AccessFlags.PUBLIC.isSet(controllerDef.accessFlags)) refuseWatched("$controller isn't public, so the extension can't reach it")
    val sessions = controllerDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == WATCHED_SESSION }
    val session = sessions.singleOrNull()
        ?: refuseWatched("expected $controller to keep one account, found ${sessions.size}")
    if (!AccessFlags.PUBLIC.isSet(session.accessFlags)) refuseWatched("$controller->${session.name} isn't public")

    val main = tray.sites.first()
    fun Instruction.readsTray(): Boolean {
        val call = watchedCall() ?: return false
        return (opcode == Opcode.INVOKE_VIRTUAL || opcode == Opcode.INVOKE_VIRTUAL_RANGE) && call.definingClass == tray.store &&
            call.name == main.lister && call.parameterTypes.map(Any::toString) == main.parameters && call.returnType == WATCHED_LIST
    }
    val viewerDef = classesLoadingString(WATCHED_VIEWER_SELECTED).singleOrNull { it.type == STORY_VIEWER }
        ?: refuseWatched("the story viewer doesn't load \"$WATCHED_VIEWER_SELECTED\"")
    if (!AccessFlags.PUBLIC.isSet(viewerDef.accessFlags)) refuseWatched("$STORY_VIEWER isn't public, so the extension can't reach it")
    // The viewer's onCreate reads the tray too, only to log its ids when it opens with no reels; the
    // reload hands each list it reads on to another call.
    val reloads = viewerDef.methods.filter { method ->
        val code = method.watchedCode()
        val reads = code.indices.filter { code[it].readsTray() }
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.watchedParameters().count { it == STORY_VIEWER } == 1 && reads.isNotEmpty() &&
            reads.all { at -> code.handsOn(at + 1) } && loadsString(method, WATCHED_VIEWER_SELECTED)
    }
    val reload = reloads.singleOrNull()
        ?: refuseWatched("expected one static method of the story viewer reloading the tray, found ${reloads.size}")
    val where = "$STORY_VIEWER->${reload.name}"
    val viewerIndex = reload.watchedParameters().indexOf(STORY_VIEWER)
    val registers = reload.implementation!!.registerCount
    val viewer = registers - reload.watchedParameters().sumOf { if (it == "J" || it == "D") 2 else 1 as Int } +
        reload.watchedParameters().take(viewerIndex).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }
    if (viewer > 15) refuseWatched("$where keeps the viewer in v$viewer, past what the hook's call can name")
    val code = reload.watchedCode()
    val jumps = reload.jumpTargets()
    val reads = code.indices.filter { code[it].readsTray() }.map { at ->
        val result = code.getOrNull(at + 1)
        if (result?.opcode != Opcode.MOVE_RESULT_OBJECT) refuseWatched("$where doesn't take the tray's list right after reading it at $at")
        val list = (result as OneRegisterInstruction).registerA
        if (list > 15) refuseWatched("$where keeps the tray's list in v$list, past what the hook's call can name")
        if (at + 2 >= code.size || at + 2 in jumps) refuseWatched("something jumps onto $where right after its read of the tray at $at")
        WatchedTrayRead(at + 2, list)
    }
    reload.requireParameterIntact(where, viewerIndex, reads.map { it.at })

    val viewerSession = watchedViewerSession(viewerDef.superclass)
    val reel = classDefByOrNull(tray.reelClass) ?: refuseWatched("${tray.reelClass}, the reel, isn't in this build")
    val broadcasts = reel.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && classDefByOrNull(field.type)?.fields?.any { it.type == WATCHED_LIVE_MARK } == true
    }
    val broadcast = broadcasts.singleOrNull()
        ?: refuseWatched("expected the reel to hold one live broadcast, found ${broadcasts.size}")
    if (!AccessFlags.PUBLIC.isSet(broadcast.accessFlags)) refuseWatched("${tray.reelClass}->${broadcast.name} isn't public")

    return WatchedTraySites(
        tray = tray,
        controller = controller,
        push = pushName,
        pushParameters = pushShape,
        controllerSession = ImmutableFieldReference(controller, session.name, session.type),
        viewerMethod = reload.name,
        viewerParameters = reload.watchedParameters(),
        reads = reads,
        viewer = viewer,
        viewerSession = viewerSession,
        broadcast = ImmutableFieldReference(tray.reelClass, broadcast.name, broadcast.type),
    )
}

/** The public getSession() the story viewer inherits from [start] or a class above it, answering the account. */
private fun BytecodePatchContext.watchedViewerSession(start: String?): MethodReference {
    var at = start
    while (at != null) {
        val classDef = classDefByOrNull(at) ?: break
        val getter = classDef.methods.singleOrNull {
            it.name == "getSession" && it.parameterTypes.isEmpty() && it.returnType == WATCHED_SESSION &&
                !AccessFlags.STATIC.isSet(it.accessFlags) && !AccessFlags.BRIDGE.isSet(it.accessFlags)
        }
        if (getter != null) {
            if (!AccessFlags.PUBLIC.isSet(classDef.accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) {
                refuseWatched("$at->getSession() isn't public, so the extension can't reach it")
            }
            return ImmutableMethodReference(at, "getSession", emptyList(), WATCHED_SESSION)
        }
        at = classDef.superclass
    }
    refuseWatched("the story viewer has no getSession() answering its account")
}

/** [findWatchedTray], or null with a warning: the patch goes in, and Hide stories you've watched keeps every account. */
internal fun BytecodePatchContext.findWatchedTrayOrWarn(): WatchedTraySites? = try {
    findWatchedTray()
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without Hide stories you've watched.")
    null
}

/**
 * Fills the extension's two stubs, then hands each list of reels the tray's adapter and the story
 * viewer get to [WATCHED_HIDE]: first thing in the controller's push, and right after each of the
 * viewer's reads of the tray.
 */
internal fun BytecodePatchContext.hideWatchedStories(found: WatchedTraySites) {
    val tray = found.tray
    val identity = tray.identity
    // Checked before anything is written, so a viewer another hook moved leaves everything as it was.
    val reload = mutableClassDefBy(STORY_VIEWER).methods.single {
        it.name == found.viewerMethod && it.watchedParameters() == found.viewerParameters
    }
    val before = reload.watchedCode()
    for (read in found.reads) {
        val taken = before.getOrNull(read.at - 1)
        if (taken?.opcode != Opcode.MOVE_RESULT_OBJECT || (taken as OneRegisterInstruction).registerA != read.list) {
            patchLog.warning(
                "$WATCHED_PATCH: $STORY_VIEWER->${found.viewerMethod} moved before its hook at ${read.at}. " +
                    "Hide suggested stories goes in without Hide stories you've watched.",
            )
            return
        }
    }
    // The account: the controller keeps it in a field, the viewer answers it. Null for anything else.
    fillStub(
        WATCHED_STORIES, "session", WATCHED_OBJECT, 2,
        """
            instance-of v0, p0, ${found.controller}
            if-eqz v0, :viewer
            check-cast p0, ${found.controller}
            iget-object v0, p0, ${found.controllerSession}
            return-object v0
            :viewer
            instance-of v0, p0, $STORY_VIEWER
            if-eqz v0, :none
            check-cast p0, $STORY_VIEWER
            invoke-virtual { p0 }, ${found.viewerSession}
            move-result-object v0
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
    )
    // What decides a reel, read the way Stories priority reads it: a live, a special entry or one it
    // can't read stays (-1), your own story stays (-2), else the reel's own seen check, 1 when every
    // story in it is watched. Three locals keep the owner and viewer IDs apart.
    fillStub(
        WATCHED_STORIES, "seen", "I", 5,
        """
            instance-of v0, p0, $WATCHED_SESSION
            if-eqz v0, :pinned
            instance-of v0, p1, ${tray.reelClass}
            if-eqz v0, :pinned
            check-cast p0, $WATCHED_SESSION
            check-cast p1, ${tray.reelClass}
            iget-object v0, p1, ${found.broadcast}
            if-nez v0, :pinned
            iget-object v0, p1, ${identity.kind}
            if-eqz v0, :pinned
            invoke-virtual { v0 }, Ljava/lang/Enum;->name()Ljava/lang/String;
            move-result-object v0
            const-string v1, "USER_REEL"
            invoke-virtual { v1, v0 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :pinned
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
            move-result v0
            if-nez v0, :pinned
            invoke-virtual { p1 }, ${identity.owner}
            move-result-object v0
            if-eqz v0, :pinned
            invoke-virtual { v0 }, ${identity.userId}
            move-result-object v1
            if-eqz v1, :pinned
            invoke-virtual { v1 }, Ljava/lang/String;->isEmpty()Z
            move-result v0
            if-nez v0, :pinned
            invoke-virtual { p0 }, ${identity.sessionId}
            move-result-object v2
            if-eqz v2, :pinned
            invoke-virtual { v2 }, Ljava/lang/String;->isEmpty()Z
            move-result v0
            if-nez v0, :pinned
            invoke-virtual { v1, v2 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
            move-result v0
            if-nez v0, :own
            invoke-virtual { p1, p0 }, ${tray.reelClass}->${tray.seenCheck}($WATCHED_SESSION)Z
            move-result v0
            return v0
            :own
            const/4 v0, -0x2
            return v0
            :pinned
            const/4 v0, -0x1
            return v0
        """,
        listOf(WATCHED_OBJECT, WATCHED_OBJECT),
    )

    // Every list the tray's adapter gets, at the push's first instruction, which nothing jumps back to.
    mutableClassDefBy(found.controller).methods.single {
        it.name == found.push && it.watchedParameters() == found.pushParameters
    }.addInstructions(
        0,
        """
            invoke-static/range { p0 .. p1 }, $WATCHED_HIDE
            move-result-object p1
        """,
    )

    // Each read of the tray in the viewer's reload, last first so the earlier places stay put.
    for (read in found.reads.sortedByDescending { it.at }) {
        reload.addInstructions(
            read.at,
            """
                invoke-static { v${found.viewer}, v${read.list} }, $WATCHED_HIDE
                move-result-object v${read.list}
            """,
        )
    }
}
