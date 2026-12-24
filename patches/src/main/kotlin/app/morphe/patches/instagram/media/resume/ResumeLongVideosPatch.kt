/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.resume

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.media.taptoplay.PLAY_INTERNAL
import app.morphe.patches.instagram.media.taptoplay.ReelsLogger
import app.morphe.patches.instagram.media.taptoplay.findReelsLogger
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Resume long videos"

internal const val RESUME_PLAYBACK = "$EXTENSION_PACKAGE/media/ResumePlayback;"
internal const val STARTED = "$RESUME_PLAYBACK->started(Ljava/lang/Object;)V"
internal const val STOPPED = "$RESUME_PLAYBACK->stopped(Ljava/lang/Object;Ljava/lang/String;)V"
internal const val REBOUND = "$RESUME_PLAYBACK->rebound(Ljava/lang/Object;)V"
internal const val ENDED = "$RESUME_PLAYBACK->ended(Ljava/lang/Object;)V"
internal const val SEEKING = "$RESUME_PLAYBACK->seeking(Ljava/lang/Object;I)V"
internal const val SESSION_ENDED = "$RESUME_PLAYBACK->sessionEnded(Ljava/lang/Object;)V"

/** The strings IgVideoPlayerImpl keeps in its own log lines, which pick each method out. */
internal const val PLAYBACK_STARTED = "Playback started "
internal const val PLAYBACK_COMPLETED = "Playback completed "
internal const val PLAYBACK_LOOPING = "Playback looping "
internal const val PREPARE_VIDEO = "IgVideoPlayerImpl.prepareVideo autoPlay:"
internal val SEEK = listOf("clips_viewer", "resume")
internal val STOP = listOf("clips_pip", "ig_text")

/**
 * The labels of the log IgVideoSource gets when its playback is marked, each written just after the
 * field it names is read: the video's ID, where it plays from and its product type. 459 dropped the
 * source's own debug dump (MEDIA_ID through IS_SPONSORED); this log, which takes the source alone
 * (`LX/05kV;->Gw4` on 386513489), is the one method holding all three.
 */
internal const val VIDEO_ID = "VIDEO_ID"
internal const val SOURCE_TYPE = "SOURCE_TYPE"
internal const val PRODUCT_TYPE_LABEL = "PRODUCT_TYPE"
internal val SOURCE_DUMP = listOf(VIDEO_ID, SOURCE_TYPE, PRODUCT_TYPE_LABEL)

/**
 * The hero player's prefetch log labels its request's sponsored flag with this, just after reading
 * it, and the request takes that flag from the IgVideoSource it's built from (see [findSponsored]).
 */
internal const val IS_SPONSORED = "IS_SPONSORED"

/** Instagram's product type, which Redex leaves under its own name. */
internal const val PRODUCT_TYPE = "Lcom/instagram/model/mediatype/ProductType;"

/** The signed-in account's session, a kept name, and its user ID field, kept too. */
internal const val RESUME_SESSION = "Lcom/instagram/common/session/UserSession;"
internal const val RESUME_USER_ID = "userId"

/** Where UserSession lets an account's session go, and its flag for a sign-out, both kept names. */
internal const val RESUME_END_SESSION = "completeEndSession"
internal const val RESUME_LOGGED_OUT = "isLoggedOut"

/** UserSession's state field, and the kept listener call the end hands the sign-out flag to. */
internal const val RESUME_SESSION_STATE = "sessionState"
internal const val RESUME_WILL_END = "onUserSessionWillEnd"

/** The position reader answers 0 past a day, so it holds this literal and the length reader doesn't. */
private const val DAY_MS = 86_400_000
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

/**
 * A long video picks up where it was left.
 *
 * IgVideoPlayerImpl, the player behind feed videos and reels, tells the extension when playback
 * starts, when it's paused or stopped, when it's given a video, when it seeks, and when a video
 * plays to its end or loops. The extension's stubs are filled with the player's position and
 * length readers, its seek, the IgVideoSource it plays, and that source's media ID, product type and
 * sponsored flag. The extension decides the rest; see its ResumePlayback.
 *
 * UserSession's completeEndSession (or, where Redex inlined it, the start of its copy) tells the
 * extension when an account's session ends, at an
 * account switch or a sign-out, with stubs for the player's session, that session's user ID and its
 * isLoggedOut flag, so the extension drops that account's waiting resumes and, at a sign-out, its
 * points, and a signed-out session's players save nothing as they let go.
 *
 * The same hooks keep the place of a feed video scrolled away from, while Instagram runs, under a
 * second switch, Keep your place in feed videos. Its stub tells a player made for the Reels viewer by
 * its video logger, as Tap to play does, so reels in the Reels tab start over. Where that logger
 * can't be found the stub stays as it is, the extension leaves the switch inert, and long videos
 * still resume.
 *
 * Everything is found before anything changes, so a build that differs stops the patch naming
 * what it couldn't find, and nothing is half done.
 */
@Suppress("unused")
val resumeLongVideosPatch = bytecodePatch(
    name = "Resume long videos",
    description = "A video or reel longer than two minutes picks up where you left off the next time you play it " +
        "on the same account. Live videos and ads start as usual. A second switch, Keep your place in feed videos, picks " +
        "up any feed video you scroll back to until you close Instagram. Starts off. Turn them on in HushGram settings > " +
        "Playback.",
    default = true,
) {
    category("Playback")
    dependsOn(settingsPatch)
    compatibleWith(*AppCompatibilities.instagram())
    dependsOn(instagramExtensionPatch)

    execute {
        requireStatusMethod("resumeLongVideos")
        resumeLongVideos()
        enableStatus("resumeLongVideos")
    }
}

/** Everything the patch needs of IgVideoPlayerImpl and IgVideoSource, found and checked before any change. */
internal class ResumePlayer(
    val player: ClassDef,
    val started: Method,
    val pause: Method,
    val stop: Method,
    val bind: Method,
    val seek: Method,
    /** The player's seek to a place alone, which the extension calls and which ends in [seek]. */
    val seekTo: Method,
    val completed: Method,
    val looping: Method,
    val position: Method,
    val length: Method,
    /** The player's hold on what it plays, and that holder's IgVideoSource. */
    val holder: FieldReference,
    val source: FieldReference,
    val mediaId: FieldReference,
    val productType: FieldReference,
    val sponsored: FieldReference,
    /** The account the player was made for: its UserSession field, and that session's user ID. */
    val session: FieldReference,
    val userId: FieldReference,
    /** Where UserSession lets the session go, and its flag saying the account signed out. */
    val sessionEnd: SessionEnd,
    val loggedOut: FieldReference,
    /** The player's video logger field and the Reels viewer's logger class, or null where they can't be found. */
    val reelsLogger: ReelsLogger?,
)

/** Where a session's end starts: the method, the index its hook goes in at, and the register holding the session. */
internal class SessionEnd(val method: Method, val index: Int, val register: String)

internal fun BytecodePatchContext.resumeLongVideos() {
    val found = findResumePlayer()
    val stubs = resumeStubs()

    val player = mutableClassDefBy(found.player.type)
    fun mutable(method: Method): MutableMethod = player.methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }
    mutable(found.started).addInstruction(0, "invoke-static/range { p0 .. p0 }, $STARTED")
    // The pause and the stop each take Instagram's reason first, which the extension reads to
    // tell a seek's pause from a real one.
    mutable(found.pause).addInstruction(0, "invoke-static/range { p0 .. p1 }, $STOPPED")
    mutable(found.stop).addInstruction(0, "invoke-static/range { p0 .. p1 }, $STOPPED")
    mutable(found.bind).addInstruction(0, "invoke-static/range { p0 .. p0 }, $REBOUND")
    mutable(found.seek).addInstruction(0, "invoke-static/range { p0 .. p1 }, $SEEKING")
    mutable(found.completed).addInstruction(0, "invoke-static/range { p0 .. p0 }, $ENDED")
    mutable(found.looping).addInstruction(0, "invoke-static/range { p0 .. p0 }, $ENDED")
    val end = found.sessionEnd
    mutableClassDefBy(end.method.definingClass).methods.single {
        it.name == end.method.name && it.parameterTypes.map(Any::toString) == end.method.parameterTypes.map(Any::toString) &&
            it.returnType == end.method.returnType
    }.addInstruction(end.index, "invoke-static/range { ${end.register} .. ${end.register} }, $SESSION_ENDED")

    stubs.fill(found)
}

/**
 * IgVideoPlayerImpl is the class of playInternal, which Tap to play finds by [PLAY_INTERNAL].
 * Each hooked method is its one instance method of its shape holding its strings; the pause is the
 * one (String) method the seek calls on its own player. 460's seek also takes a tag, empty when the
 * old (int, boolean, boolean) one hands a seek on (`LX/05Wb;->A0Z` to `A0X` on 386614099), and one
 * caller hands it a tag of its own (`LX/0lFG;->A03`), so the hook goes in where both end up. The position reader is the int reader
 * holding [DAY_MS], and the length reader the other one, which narrows a long.
 */
internal fun BytecodePatchContext.findResumePlayer(): ResumePlayer {
    val internals = mutableListOf<Method>()
    classesHolding(PLAY_INTERNAL).forEach { classDef -> classDef.methods.filterTo(internals) { PLAY_INTERNAL in it.strings() } }
    val playInternal = internals.singleOrNull()
        ?: throw PatchException("$PATCH: expected one method holding \"$PLAY_INTERNAL\", found ${internals.size}")
    val player = classDefBy(playInternal.definingClass)

    fun single(what: String, found: List<Method>): Method = found.singleOrNull()
        ?: throw PatchException("$PATCH: expected one $what in ${player.type}, found ${found.size}")
    fun instance(parameters: List<String>?, returns: String, filter: (Method) -> Boolean): List<Method> =
        player.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null && method.returnType == returns &&
                (parameters == null || method.parameterTypes.map(Any::toString) == parameters) && filter(method)
        }

    val started = single("(long, long) callback holding \"$PLAYBACK_STARTED\"",
        instance(listOf("J", "J"), "V") { PLAYBACK_STARTED in it.strings() })
    val completed = single("one-argument callback holding \"$PLAYBACK_COMPLETED\"",
        instance(null, "V") { it.parameterTypes.size == 1 && PLAYBACK_COMPLETED in it.strings() })
    val looping = single("callback holding \"$PLAYBACK_LOOPING\"", loopingCallbacks(player))
    val bind = single("one-argument bind holding \"$PREPARE_VIDEO\"",
        instance(null, "V") { it.parameterTypes.size == 1 && PREPARE_VIDEO in it.strings() })
    val seek = single("(int, String, boolean, boolean) seek holding $SEEK",
        instance(listOf("I", STRING, "Z", "Z"), "V") { it.strings().containsAll(SEEK) })
    val seekTo = single("(int, boolean, boolean) seek calling ${seek.name}", instance(listOf("I", "Z", "Z"), "V") { method ->
        method.code().any { instruction ->
            val call = instruction.methodReference()
            call?.definingClass == player.type && call.name == seek.name && call.parameterTypes.map(Any::toString) == seek.parameterTypes.map(Any::toString)
        }
    })
    val stop = single("(String, boolean) stop holding $STOP",
        instance(listOf(STRING, "Z"), "V") { it.strings().containsAll(STOP) })

    val pauses = seek.code().mapNotNull { instruction ->
        instruction.methodReference()?.takeIf {
            instruction.opcode == Opcode.INVOKE_VIRTUAL && it.definingClass == player.type && it.returnType == "V" &&
                it.parameterTypes.map(Any::toString) == listOf(STRING)
        }?.name
    }.distinct()
    val pause = single("(String) pause the seek calls", instance(listOf(STRING), "V") { it.name in pauses })

    val readers = instance(emptyList(), "I") { true }
    val position = single("int reader holding $DAY_MS", readers.filter { reader -> reader.code().any { it.loads(DAY_MS) } })
    val length = single("int reader narrowing a long", readers.filter { reader ->
        reader != position && reader.code().any { it.opcode == Opcode.LONG_TO_INT }
    })

    val (dump, sourceClass) = findSourceDump()
    val labelled = dump.labelledReads(sourceClass.type)
    val mediaId = labelled.field(VIDEO_ID, dump, STRING)
    val productType = labelled.field(PRODUCT_TYPE_LABEL, dump, PRODUCT_TYPE)
    val sponsored = findSponsored(sourceClass)

    val (holder, sourceField) = player.sourcePath(sourceClass.type, mediaId)

    // Whose points the player reads and writes: the UserSession its constructor is given, and the
    // session's user ID. The extension keeps each account's points apart by it.
    val sessions = player.fields.filter { it.type == RESUME_SESSION && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val session = sessions.singleOrNull()
        ?: throw PatchException("$PATCH: expected one $RESUME_SESSION field in ${player.type}, found ${sessions.size}")
    val sessionClass = classDefByOrNull(RESUME_SESSION)
        ?: throw PatchException("$PATCH: $RESUME_SESSION isn't in this build")
    val userId = sessionClass.fields.singleOrNull { it.name == RESUME_USER_ID && it.type == STRING }
        ?: throw PatchException("$PATCH: $RESUME_SESSION has no $RESUME_USER_ID:$STRING")
    // Where Instagram lets a session go, at an account switch and at a sign-out, and the flag that
    // tells the two apart. The extension forgets that account's waiting resumes, and its points at a sign-out.
    val sessionEnd = findSessionEnd(sessionClass)
    val loggedOut = sessionClass.fields.singleOrNull { it.name == RESUME_LOGGED_OUT && it.type == "Z" }
        ?: throw PatchException("$PATCH: $RESUME_SESSION has no $RESUME_LOGGED_OUT:Z")

    // The extension's stubs reach these from outside Instagram's packages.
    val holderClass = classDefByOrNull(holder.type)
        ?: throw PatchException("$PATCH: ${holder.type}, what the player plays, isn't in this build")
    listOf(player, holderClass, sourceClass, sessionClass).forEach { reachable ->
        if (!AccessFlags.PUBLIC.isSet(reachable.accessFlags)) {
            throw PatchException("$PATCH: ${reachable.type} isn't public, so the extension can't reach it")
        }
    }
    listOf(position, length, seekTo).forEach { method ->
        if (!AccessFlags.PUBLIC.isSet(method.accessFlags)) {
            throw PatchException("$PATCH: ${player.type}->${method.name} isn't public, so the extension can't call it")
        }
    }
    listOf(player to holder, holderClass to sourceField, sourceClass to mediaId, sourceClass to productType,
        sourceClass to sponsored, player to session, sessionClass to userId, sessionClass to loggedOut,
    ).forEach { (owner, field) ->
        val declared = owner.fields.singleOrNull { it.name == field.name && it.type == field.type }
            ?: throw PatchException("$PATCH: ${owner.type} doesn't declare ${field.name}:${field.type}")
        if (!AccessFlags.PUBLIC.isSet(declared.accessFlags) || AccessFlags.STATIC.isSet(declared.accessFlags)) {
            throw PatchException("$PATCH: ${owner.type}->${field.name} isn't a public instance field, so the extension can't read it")
        }
    }

    return ResumePlayer(player, started, pause, stop, bind, seek, seekTo, completed, looping, position, length,
        holder, sourceField, mediaId, productType, sponsored, session, userId, sessionEnd, loggedOut,
        findReelsLoggerOrWarn(player))
}

/**
 * The callbacks [player] has for a video starting over: its no-argument methods that tell a screen reader
 * [PLAYBACK_LOOPING] themselves, or hand the video's label to the one method that does (460 moves those steps
 * out of LX/05Wb;->Fqp, the callback on arm64, to LX/05Wk;->A02(String), which a static outside the player
 * calls too).
 */
internal fun BytecodePatchContext.loopingCallbacks(player: ClassDef): List<Method> = player.methods.filter { method ->
    !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null && method.returnType == "V" &&
        method.parameterTypes.isEmpty() && (loadsString(method, PLAYBACK_LOOPING) || method.code().any { step ->
            val said = step.methodReference()?.takeIf { it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(STRING) }
            said != null && said.definingClass != player.type && classDefByOrNull(said.definingClass)?.methods?.any {
                it.name == said.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(STRING) &&
                    it.implementation != null && loadsString(it, PLAYBACK_LOOPING)
            } == true
        })
}

/**
 * The Reels viewer's video logger, as Tap to play finds it, for Keep your place in feed videos to
 * leave the Reels tab's players be. The extension reads the player's logger field and the logger's
 * class from outside Instagram's packages, so both must be public. Without them this warns and
 * answers null, and the extension's reelsViewer stub keeps its own answer, which leaves the switch inert.
 */
private fun BytecodePatchContext.findReelsLoggerOrWarn(player: ClassDef): ReelsLogger? {
    val logger = try {
        findReelsLogger(player.type)
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. $PATCH goes in, but Keep your place in feed videos stays off.")
        return null
    }
    val field = player.fields.single { it.name == logger.field.name && it.type == logger.field.type }
    val hidden = listOf(logger.field.toString() to field.accessFlags, logger.type to classDefBy(logger.type).accessFlags)
        .filter { !AccessFlags.PUBLIC.isSet(it.second) }.map { it.first }
    if (hidden.isNotEmpty()) {
        patchLog.warning("$PATCH: the extension can't read ${hidden.joinToString()}, not public. $PATCH goes in, " +
            "but Keep your place in feed videos stays off.")
        return null
    }
    return logger
}

/** How IgVideoPlayerImpl reaches the media ID of what it plays: its own field, that holder's IgVideoSource, and the ID. */
internal class PlayerVideoId(val holder: FieldReference, val source: FieldReference, val mediaId: FieldReference)

/**
 * [PlayerVideoId] for [player], found as [findResumePlayer] finds it, for a patch that reads the
 * media ID alone. Every class and field on the way is public, or this throws.
 */
internal fun BytecodePatchContext.findPlayerVideoId(player: ClassDef): PlayerVideoId {
    val (dump, sourceClass) = findSourceDump()
    val mediaId = dump.labelledReads(sourceClass.type).field(VIDEO_ID, dump, STRING)
    val (holder, sourceField) = player.sourcePath(sourceClass.type, mediaId)
    val holderClass = classDefByOrNull(holder.type)
        ?: throw PatchException("$PATCH: ${holder.type}, what the player plays, isn't in this build")
    listOf(player, holderClass, sourceClass).forEach { reachable ->
        if (!AccessFlags.PUBLIC.isSet(reachable.accessFlags)) {
            throw PatchException("$PATCH: ${reachable.type} isn't public, so the extension can't reach it")
        }
    }
    listOf(player to holder, holderClass to sourceField, sourceClass to mediaId).forEach { (owner, field) ->
        val declared = owner.fields.singleOrNull { it.name == field.name && it.type == field.type }
            ?: throw PatchException("$PATCH: ${owner.type} doesn't declare ${field.name}:${field.type}")
        if (!AccessFlags.PUBLIC.isSet(declared.accessFlags) || AccessFlags.STATIC.isSet(declared.accessFlags)) {
            throw PatchException("$PATCH: ${owner.type}->${field.name} isn't a public instance field, so the extension can't read it")
        }
    }
    return PlayerVideoId(holder, sourceField, mediaId)
}

/**
 * Where Instagram lets a session go. Through 453 it's UserSession's own completeEndSession, hooked
 * first with the session itself. 454's Redex inlined it into the session manager's end
 * (`LX/02da;->A02` on 386014758), so there the end starts at the last read of the session's state
 * before a listener is handed its sign-out flag: one such method, the hook going in at that read
 * with the session's register, and nothing jumping onto it.
 */
private fun BytecodePatchContext.findSessionEnd(sessionClass: ClassDef): SessionEnd {
    sessionClass.methods.singleOrNull {
        it.name == RESUME_END_SESSION && it.parameterTypes.isEmpty() && it.returnType == "V" &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
    }?.let { return SessionEnd(it, 0, "p0") }

    val starts = classesAccessing(RESUME_SESSION, RESUME_LOGGED_OUT, Opcode.IGET_BOOLEAN).distinctBy { it.type }
        .flatMap { it.methods }.mapNotNull { method ->
            val code = method.code()
            val tell = code.indices.firstOrNull { at -> code.handsSignOut(at) } ?: return@mapNotNull null
            val session = (code[tell] as TwoRegisterInstruction).registerB
            val start = (tell - 1 downTo 0).firstOrNull { at ->
                val field = (code[at] as? ReferenceInstruction)?.reference as? FieldReference
                code[at].opcode == Opcode.IGET_OBJECT && field?.definingClass == RESUME_SESSION &&
                    field.name == RESUME_SESSION_STATE && (code[at] as TwoRegisterInstruction).registerB == session
            } ?: return@mapNotNull null
            if (start in method.jumpTargets()) {
                throw PatchException("$PATCH: something in ${method.definingClass}->${method.name} jumps onto the session's end at $start")
            }
            SessionEnd(method, start, "v$session")
        }
    return starts.singleOrNull()
        ?: throw PatchException("$PATCH: $RESUME_SESSION has no $RESUME_END_SESSION()V, and ${starts.size} methods, not one, " +
            "read its $RESUME_SESSION_STATE and then hand $RESUME_WILL_END its $RESUME_LOGGED_OUT")
}

/** Whether [at] reads a session's sign-out flag and the next instruction hands it to [RESUME_WILL_END]. */
private fun List<Instruction>.handsSignOut(at: Int): Boolean {
    val read = this[at]
    val field = (read as? ReferenceInstruction)?.reference as? FieldReference
    if (read.opcode != Opcode.IGET_BOOLEAN || field?.definingClass != RESUME_SESSION || field.name != RESUME_LOGGED_OUT) return false
    val call = getOrNull(at + 1) ?: return false
    val target = call.methodReference() ?: return false
    return call.opcode == Opcode.INVOKE_INTERFACE && target.name == RESUME_WILL_END &&
        target.parameterTypes.map(Any::toString) == listOf("Z") &&
        (call as FiveRegisterInstruction).registerCount == 2 && call.registerD == (read as TwoRegisterInstruction).registerA
}

/**
 * IgVideoSource's log ([SOURCE_DUMP]) and the source, its one parameter: one method holding every
 * label, or this throws.
 */
private fun BytecodePatchContext.findSourceDump(): Pair<Method, ClassDef> {
    val dumps = mutableListOf<Method>()
    classesHolding(*SOURCE_DUMP.toTypedArray()).forEach { classDef ->
        classDef.methods.filterTo(dumps) { it.strings().containsAll(SOURCE_DUMP) }
    }
    val dump = dumps.singleOrNull()
        ?: throw PatchException("$PATCH: expected one method holding $SOURCE_DUMP, found ${dumps.size}")
    val source = dump.parameterTypes.singleOrNull()?.toString()
        ?: throw PatchException("$PATCH: ${dump.definingClass}->${dump.name}, IgVideoSource's log, takes " +
            "${dump.parameterTypes.size} parameters, not the source alone")
    val sourceClass = classDefByOrNull(source)
        ?: throw PatchException("$PATCH: IgVideoSource $source isn't in this build")
    return dump to sourceClass
}

private val FIELD_READS = setOf(
    Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
)

/**
 * The fields of [source] that [this], IgVideoSource's log, reads between one of its [SOURCE_DUMP]
 * labels and the next, by the label written after them. Other strings it loads, like the empty
 * string standing in for a missing product type, don't count as labels.
 */
private fun Method.labelledReads(source: String): Map<String, List<FieldReference>> {
    val reads = mutableMapOf<String, List<FieldReference>>()
    var since = mutableListOf<FieldReference>()
    for (instruction in code()) {
        val reference = (instruction as? ReferenceInstruction)?.reference
        if (reference is StringReference && reference.string in SOURCE_DUMP &&
            (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO)
        ) {
            reads.putIfAbsent(reference.string, since.distinctBy { it.toString() })
            since = mutableListOf()
        } else if (reference is FieldReference && instruction.opcode in FIELD_READS && reference.definingClass == source) {
            since += reference
        }
    }
    return reads
}

/**
 * IgVideoSource's sponsored flag. 459's source no longer logs it, but the hero player's request
 * carries a copy: the prefetch log reads the request's flag just before labelling it
 * [IS_SPONSORED] (`LX/06vk;->A0P` reads `LX/02n5;->A0c` on 386513489), one constructor of the
 * request stores that flag from one of its parameters, and where the request is built from the
 * source (`LX/06vk;->A03`), that parameter is handed one of the source's flags, read from it and
 * moved along. Exactly one labelled flag, one such constructor parameter and one source flag, or
 * this throws.
 */
private fun BytecodePatchContext.findSponsored(source: ClassDef): FieldReference {
    val copies = classesHolding(IS_SPONSORED).flatMap { it.methods }.flatMap { method ->
        val code = method.code()
        code.indices.filter { code[it].loadsString(IS_SPONSORED) }.mapNotNull { code.flagReadBefore(it) }
    }.distinctBy { it.toString() }
    val copy = copies.singleOrNull()
        ?: throw PatchException("$PATCH: expected one flag read just before \"$IS_SPONSORED\", found ${copies.size}")

    val request = classDefByOrNull(copy.definingClass)
        ?: throw PatchException("$PATCH: ${copy.definingClass}, the request holding the sponsored copy, isn't in this build")
    val stores = request.methods.filter { it.name == "<init>" }.mapNotNull { constructor ->
        val code = constructor.code()
        code.indices.filter { at ->
            val store = code[at]
            store.opcode == Opcode.IPUT_BOOLEAN && (store as ReferenceInstruction).reference.toString() == copy.toString() &&
                (store as TwoRegisterInstruction).registerB == constructor.thisRegister()
        }.mapNotNull { at -> constructor.parameterAt(code.movedFrom(at, (code[at] as TwoRegisterInstruction).registerA)) }
            .distinct().singleOrNull()?.let { constructor to it }
    }
    val (constructor, parameter) = stores.singleOrNull()
        ?: throw PatchException("$PATCH: expected one constructor of ${request.type} storing $copy from a parameter, found ${stores.size}")

    val parameters = constructor.parameterTypes.map(Any::toString)
    val flags = classesCalling(request.type, "<init>", parameters, "V").flatMap { it.methods }.flatMap { method ->
        val code = method.code()
        code.indices.filter { at ->
            val call = code[at].methodReference()
            (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                call?.definingClass == request.type && call.name == "<init>" && call.parameterTypes.map(Any::toString) == parameters
        }.mapNotNull { at ->
            code.booleanReadFeeding(at, code[at].argumentRegister(parameters, parameter))
                ?.takeIf { it.definingClass == source.type }
        }
    }.distinctBy { it.toString() }
    return flags.singleOrNull()
        ?: throw PatchException("$PATCH: expected one ${source.type} flag handed to ${request.type}'s $copy, found ${flags.size}")
}

/** Whether [this] loads exactly [value]. */
private fun Instruction.loadsString(value: String): Boolean =
    (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
        ((this as ReferenceInstruction).reference as StringReference).string == value

/**
 * The boolean field read just before the label at [label], past the Boolean.valueOf boxing it and
 * its move-result, or null where something else comes first.
 */
private fun List<Instruction>.flagReadBefore(label: Int): FieldReference? {
    var at = label - 1
    while (at >= 0) {
        val instruction = this[at]
        val call = instruction.methodReference()
        val boxes = (instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
            call?.definingClass == "Ljava/lang/Boolean;" && call.name == "valueOf"
        if (!boxes && instruction.opcode != Opcode.MOVE_RESULT_OBJECT) break
        at--
    }
    val read = getOrNull(at) ?: return null
    return if (read.opcode == Opcode.IGET_BOOLEAN) (read as ReferenceInstruction).reference as FieldReference else null
}

/** The register `this` comes in, in an instance method: the first of its parameter registers. */
private fun Method.thisRegister(): Int = localRegisterCount()

/**
 * Which of [this]'s parameters [register] is, counting wide ones as two registers, or null where it
 * isn't one. `this` isn't a parameter.
 */
private fun Method.parameterAt(register: Int?): Int? {
    if (register == null) return null
    var next = thisRegister() + 1
    parameterTypes.map(Any::toString).forEachIndexed { index, type ->
        if (register == next) return index
        next += if (type == "J" || type == "D") 2 else 1
    }
    return null
}

/**
 * The register whose value [register] holds at [at], followed back through moves, where nothing
 * else writes it before: a parameter's own register, or null where something other than a move wrote it.
 */
private fun List<Instruction>.movedFrom(at: Int, register: Int): Int? {
    var wanted = register
    for (index in at - 1 downTo 0) {
        when (writes(this[index], wanted)) {
            SourceWrite.NONE -> continue
            SourceWrite.MOVE -> wanted = (this[index] as TwoRegisterInstruction).registerB
            SourceWrite.OTHER -> return null
        }
    }
    return wanted
}

/** The boolean field whose read reaches [register] at [at], followed back through moves, or null. */
private fun List<Instruction>.booleanReadFeeding(at: Int, register: Int): FieldReference? {
    var wanted = register
    for (index in at - 1 downTo 0) {
        val instruction = this[index]
        when (writes(instruction, wanted)) {
            SourceWrite.NONE -> continue
            SourceWrite.MOVE -> wanted = (instruction as TwoRegisterInstruction).registerB
            SourceWrite.OTHER -> return if (instruction.opcode == Opcode.IGET_BOOLEAN && (instruction as OneRegisterInstruction).registerA == wanted) {
                (instruction as ReferenceInstruction).reference as FieldReference
            } else {
                null
            }
        }
    }
    return null
}

private enum class SourceWrite { NONE, MOVE, OTHER }

private val MOVES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)

/** Whether [instruction] writes [register]: not at all, as a plain move, or otherwise (a wide write over it included). */
private fun writes(instruction: Instruction, register: Int): SourceWrite {
    val written = (instruction as? OneRegisterInstruction)?.registerA ?: return SourceWrite.NONE
    val opcode = instruction.opcode
    if (!opcode.setsRegister()) return SourceWrite.NONE
    if (opcode.setsWideRegister()) return if (written == register || written + 1 == register) SourceWrite.OTHER else SourceWrite.NONE
    if (written != register) return SourceWrite.NONE
    return if (opcode in MOVES) SourceWrite.MOVE else SourceWrite.OTHER
}

/** The register a call passes its parameter at [index] of [parameters] in, past the receiver. */
private fun Instruction.argumentRegister(parameters: List<String>, index: Int): Int {
    val offset = parameters.take(index).fold(1) { registers, type -> registers + if (type == "J" || type == "D") 2 else 1 }
    return when (this) {
        is RegisterRangeInstruction -> startRegister + offset
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG)[offset]
        else -> throw PatchException("$PATCH: $opcode isn't a call")
    }
}

private fun Map<String, List<FieldReference>>.field(label: String, dump: Method, type: String): FieldReference {
    val fields = get(label).orEmpty()
    val field = fields.singleOrNull()
        ?: throw PatchException("$PATCH: ${dump.definingClass}->${dump.name} reads ${fields.size} IgVideoSource fields before \"$label\", expected one")
    if (field.type != type) {
        throw PatchException("$PATCH: the IgVideoSource field before \"$label\" is ${field.name}:${field.type}, not a $type")
    }
    return field
}

/**
 * How [this], the player, reaches the IgVideoSource it plays: its media ID reader reads a field of
 * its own, that field's IgVideoSource, and [mediaId] from it, and returns it. Exactly one such path.
 */
private fun ClassDef.sourcePath(source: String, mediaId: FieldReference): Pair<FieldReference, FieldReference> {
    val paths = methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == STRING
    }.mapNotNull { reader ->
        val code = reader.code()
        val reads = code.filter { it.opcode == Opcode.IGET_OBJECT }.map { it to (it as ReferenceInstruction).reference as FieldReference }
        if (reads.size != 3 || code.none { it.opcode == Opcode.RETURN_OBJECT }) return@mapNotNull null
        val (first, holder) = reads[0]
        val sourceField = reads[1].second
        val id = reads[2].second
        val fromThis = (first as TwoRegisterInstruction).registerB == reader.localRegisterCount()
        if (!fromThis || holder.definingClass != type || sourceField.definingClass != holder.type ||
            sourceField.type != source || id.toString() != mediaId.toString()
        ) {
            null
        } else {
            holder to sourceField
        }
    }.distinctBy { (holder, sourceField) -> "$holder $sourceField" }
    return paths.singleOrNull()
        ?: throw PatchException("$PATCH: expected one way from $type to its IgVideoSource's ${mediaId.name}, found ${paths.size}")
}

/** The extension's stubs, found before anything changes, and the step that fills them. */
private class ResumeStubs(
    val position: MutableMethod,
    val duration: MutableMethod,
    val videoSource: MutableMethod,
    val videoId: MutableMethod,
    val productType: MutableMethod,
    val sponsored: MutableMethod,
    val seekPlayer: MutableMethod,
    val playerSession: MutableMethod,
    val sessionUserId: MutableMethod,
    val sessionLoggedOut: MutableMethod,
    val reelsViewer: MutableMethod,
) {
    fun fill(found: ResumePlayer) {
        val player = found.player.type
        // Hooks only ever hand it the player. Left alone, the stub answers that it couldn't tell.
        found.reelsLogger?.let { logger ->
            reelsViewer.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, $player
                    iget-object p0, p0, ${logger.field}
                    instance-of p0, p0, ${logger.type}
                    return p0
                """,
            )
        }
        listOf(position to found.position, duration to found.length).forEach { (stub, reader) ->
            stub.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, $player
                    invoke-virtual/range { p0 .. p0 }, $player->${reader.name}()I
                    move-result p0
                    return p0
                """,
            )
        }
        // Answers an Object, so its ways out may meet at one return.
        videoSource.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $player
                iget-object p0, p0, ${found.holder}
                if-eqz p0, :none
                iget-object p0, p0, ${found.source}
                :none
                return-object p0
            """,
        )
        val source = found.source.type
        listOf(videoId to found.mediaId, productType to found.productType).forEach { (stub, field) ->
            stub.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, $source
                    iget-object p0, p0, $field
                    return-object p0
                """,
            )
        }
        sponsored.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $source
                iget-boolean p0, p0, ${found.sponsored}
                return p0
            """,
        )
        playerSession.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $player
                iget-object p0, p0, ${found.session}
                return-object p0
            """,
        )
        sessionUserId.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $RESUME_SESSION
                iget-object p0, p0, ${found.userId}
                return-object p0
            """,
        )
        sessionLoggedOut.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $RESUME_SESSION
                iget-boolean p0, p0, ${found.loggedOut}
                return p0
            """,
        )
        // The stub's own registers are its four parameters, p0 to p3, all below v16, so the
        // plain invoke names them.
        seekPlayer.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $player
                invoke-virtual { p0, p1, p2, p3 }, $player->${found.seekTo.name}(IZZ)V
                const/4 p0, 0x1
                return p0
            """,
        )
    }
}

private fun BytecodePatchContext.resumeStubs(): ResumeStubs {
    val extension = mutableClassDefBy(RESUME_PLAYBACK)
    fun stub(name: String, parameters: List<String>, returns: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == parameters
    } ?: throw PatchException("$PATCH: $RESUME_PLAYBACK has no static $returns $name(${parameters.joinToString("")})")

    return ResumeStubs(
        position = stub("position", listOf(OBJECT), "I"),
        duration = stub("duration", listOf(OBJECT), "I"),
        videoSource = stub("videoSource", listOf(OBJECT), OBJECT),
        videoId = stub("videoId", listOf(OBJECT), STRING),
        productType = stub("productType", listOf(OBJECT), OBJECT),
        sponsored = stub("sponsored", listOf(OBJECT), "Z"),
        seekPlayer = stub("seekPlayer", listOf(OBJECT, "I", "Z", "Z"), "Z"),
        playerSession = stub("playerSession", listOf(OBJECT), OBJECT),
        sessionUserId = stub("sessionUserId", listOf(OBJECT), STRING),
        sessionLoggedOut = stub("sessionLoggedOut", listOf(OBJECT), "Z"),
        reelsViewer = stub("reelsViewer", listOf(OBJECT), "I"),
    )
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.strings(): Set<String> = code().mapNotNull { instruction ->
    if (instruction.opcode != Opcode.CONST_STRING && instruction.opcode != Opcode.CONST_STRING_JUMBO) null
    else ((instruction as ReferenceInstruction).reference as StringReference).string
}.toSet()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.loads(value: Int): Boolean =
    (opcode == Opcode.CONST || opcode == Opcode.CONST_HIGH16) && (this as NarrowLiteralInstruction).narrowLiteral == value
