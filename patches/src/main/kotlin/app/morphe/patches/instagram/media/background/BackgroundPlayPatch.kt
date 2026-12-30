/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.carouselBridge
import app.morphe.patches.instagram.download.imageBridges
import app.morphe.patches.instagram.download.mediaTypeBridge
import app.morphe.patches.instagram.download.musicBridges
import app.morphe.patches.instagram.media.taptoplay.findPlayInternal
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val PATCH = "Keep playing in the background"

internal const val BACKGROUND_PLAY = "$EXTENSION_PACKAGE/media/BackgroundPlay;"

/** Asked with the player and the reason before each pause and stop; yes keeps the video playing. */
internal const val HOLD = "$BACKGROUND_PLAY->hold(Ljava/lang/Object;Ljava/lang/String;)Z"

/** Asked with the player and the reason before each release; yes keeps the player until the session ends. */
internal const val RELEASING = "$BACKGROUND_PLAY->releasing(Ljava/lang/Object;Ljava/lang/String;)Z"
internal const val STARTED_PLAYING = "$BACKGROUND_PLAY->started(Ljava/lang/Object;)V"

/** Told by the story player each time its video is ready, with the start it parked while paused, or null. */
internal const val STORY_PREPARED = "$BACKGROUND_PLAY->storyPrepared(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val VOLUME = "$BACKGROUND_PLAY->volume(Ljava/lang/Object;F)V"
internal const val LEAVING = "$BACKGROUND_PLAY->leaving(Landroid/app/Activity;)V"

/** The extension's foreground service, which the manifest has to declare. */
internal const val BACKGROUND_PLAY_SERVICE = "app.hushgram.extension.instagram.media.BackgroundPlayService"
internal val SERVICE_PERMISSIONS = listOf("android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK")

/** The activity every Instagram screen extends, which Redex leaves under its own name. */
private const val IG_ACTIVITY = "Lcom/instagram/base/activity/IgFragmentActivity;"

/** The strings IgVideoPlayerImpl's pause and stop compare their reason with, or log. */
internal const val FRAGMENT_PAUSED = "fragment_paused"
internal const val SINGLE_TAP_PAUSED = "single_tap_paused"
internal const val UI_THREAD = "This operation must be run on UI thread."
internal const val RESUME = "resume"

/** The reason the story viewer hands its player as it resumes, which only a few classes load. */
internal const val FRAGMENT_RESUMED = "fragment_resumed"
private const val AUDIO_FOCUS_LISTENER = "Landroid/media/AudioManager\$OnAudioFocusChangeListener;"

private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val RUNNABLE = "Ljava/lang/Runnable;"

/**
 * A resource patch, so Manager decodes the manifest and writes the edited copy back. Declared
 * before [backgroundPlayPatch], since a file's vals start in order and a later one is still null
 * when the patch that depends on it is built.
 */
internal val backgroundPlayServicePatch = patch {
    execute {
        document("AndroidManifest.xml").use(::addBackgroundPlayService)
    }
}

/**
 * A feed video or a reel playing with sound keeps going when you leave Instagram or turn the
 * screen off, with a notification to pause or stop it (#497).
 *
 * Instagram stops its players as each screen pauses: the fragment hands IgVideoPlayerImpl's pause
 * or stop "fragment_paused", and the Reels viewer releases its player as its fragment stops. Stories
 * may play on the story viewer's own player instead ([StoryPlayerSites]), which Instagram's server
 * settings pick per account, and which its fragment pauses the same way. The extension keeps a
 * list of the players that started lately (playInternal or the story player's start tells it) and
 * the volume each was set to, and when you leave Instagram (the activity's leave hint, or the
 * screen going off) it picks the one still playing with sound. Until that activity stops, and
 * while the extension's media service runs after it, the pauses and the stop ask the extension
 * first and return without doing anything when it says to hold. The release asks too, and a held
 * one goes through when the session ends, which coming back to Instagram does before its screens
 * start again. Audio focus, a mute, coming back or the notification's Stop all end the session.
 * A story that ends in the background slides to the next one on a spring, which only moves on the
 * screen's frames, so the spring system tells the extension each time one sets off, and it steps
 * the system by hand while Instagram is hidden: see [keepSpringsMoving]. The next story's player is
 * paused then, as Instagram's screen is, so its prepared callback parks the start instead of
 * running it. That callback tells the extension what it parked, and the extension resumes it.
 * The notification's Pause and Play reach either player through stubs this patch fills. The
 * manifest gets the service, and the foreground service permissions when Instagram doesn't ask
 * for them already.
 *
 * Its second switch, Picture in picture for reels (#572), turns on the small window Instagram
 * already has for reels and keeps behind a server flag: see [allowReelsPip]. Leaving the Reels
 * viewer then shrinks the reel into a window that keeps playing, and the hold above steps aside
 * while Instagram is in that window. Pause button in the reels window (#873) adds Pause and Play
 * to that window's buttons: see [addReelsPipButtons]. A tap there waited behind Instagram's keep-warm
 * rounds, so a round arriving while a window is up returns at once: see [skipWarmRoundsInWindow].
 * Previous and next in the reels window gives
 * it Instagram's own Previous and Next, which a server flag keeps off: see [addReelsPipSkips].
 * Photos and carousels in the reels window lets those reels past the window's video question: see
 * [addReelsPipStills]. The window binds a picture's reel to no player, or a picture with a song to
 * its song (#1129), and lays the picture over it, with a carousel's dots: see [addReelsPipBind]. The
 * song's player has to be the one the background hooks hear from. Its Previous and Next turn a carousel's pages before
 * going to another reel: see [addReelsPipTurns]. Keep reels playing out of the window (#1089) needs no
 * hook of its own: the release, pause and start hooks hand the extension's ReelsPipExpand the
 * window's release as it goes. Picture in picture for stories makes a window Instagram has none of for stories: see
 * [keepStoriesInPip], and keeps the reels viewer's last reel out of it: see [keepReelsOutOfStoryWindow]. A screen back from either window has Instagram's map of the window's width
 * emptied, so captions aren't laid out at the window's width afterwards: see [forgetWindowWidths].
 * Each account's feed caption builders, which break the text at the width they were made at, are
 * made again then at the screen's width: see [keepCaptionBuilders].
 */
@Suppress("unused")
val backgroundPlayPatch = patch(
    name = "Keep playing in the background",
    description = "A video or reel playing with sound keeps going when you leave Instagram or turn the screen off, " +
        "with a notification to pause or stop it. Two more switches play reels or stories in a small window when " +
        "you leave instead, and another keeps that window playing with the screen off. All start off. Turn them " +
        "on in HushGram settings > Playback.",
) {
    category("Playback")
    dependsOn(settingsPatch, instagramExtensionPatch, backgroundPlayServicePatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("backgroundPlay")
        val sites = findBackgroundPlaySites()
        val pip = findReelsPipChecks(PATCH)
        val pipButtons = findReelsPipButtons(PATCH)
        val pipSkips = findReelsPipSkips(PATCH)
        val pipStills = findReelsPipStills(PATCH, pipButtons.builder)
        val pipBind = findReelsPipBind(PATCH)
        if (pipBind.playerType != sites.player) {
            throw PatchException("$PATCH: the reels window hands its video to ${pipBind.playerType}, not to ${sites.player}")
        }
        val pipTurns = findReelsPipTurns(PATCH)
        val warmRound = findKeepWarmRound(PATCH)
        val stillBridges = listOf(mediaTypeBridge(PATCH), carouselBridge(PATCH), imageBridges(PATCH), musicBridges(PATCH))
        val stories = findStoriesPip(PATCH)
        val storyWindowOwner = findWindowOwnerCheck(PATCH)
        val springs = findSpringActivate(PATCH)
        val widths = findWindowWidths(PATCH)
        val captions = findCaptionBuilders(PATCH)
        keepPlayingInBackground(sites)
        keepSpringsMoving(PATCH, springs)
        allowReelsPip(PATCH, pip)
        addReelsPipButtons(PATCH, pipButtons)
        addReelsPipSkips(PATCH, pipSkips)
        addReelsPipStills(PATCH, pipStills)
        addReelsPipBind(PATCH, pipBind)
        addReelsPipTurns(PATCH, pipTurns)
        skipWarmRoundsInWindow(PATCH, warmRound)
        stillBridges.forEach { it() }
        keepStoriesInPip(PATCH, stories)
        keepReelsOutOfStoryWindow(PATCH, storyWindowOwner)
        forgetWindowWidths(widths)
        keepCaptionBuilders(captions)
        enableStatus("backgroundPlay")
    }
}

/**
 * The methods this patch changes or calls, all IgVideoPlayerImpl's, [player], but [leaveHint]:
 * [playInternal], [pause] (String), [stop] (String, boolean), [release] (String), [play] (String,
 * boolean), [isPlaying] and [setVolume] (float, int), and [engine], its IgGrootPlayer field, plus
 * the [story] player's.
 */
internal class BackgroundPlaySites(
    val player: String,
    val playInternal: Method,
    val pause: Method,
    val stop: Method,
    val release: Method,
    val play: Method,
    val isPlaying: MethodReference,
    val setVolume: Method,
    val engine: String,
    val leaveHint: Method,
    val story: StoryPlayerSites,
)

/**
 * The story viewer's own player ([type]), which drives the same engine as IgVideoPlayerImpl but
 * none of its methods: [pause] (String) and [resume] (String, boolean), [start], its static
 * (player, String, boolean, boolean) start, the volume setter [setVolume] (float, int), [engine],
 * its engine field, and [playing], the engine fields (none from 458) and the no-argument boolean its pause
 * reads to know whether the video plays. [prepared] is the callback the engine calls once the
 * video is ready, and [parked] the Runnable field it keeps the start in while the player is paused,
 * which the resume runs.
 */
internal class StoryPlayerSites(
    val type: String,
    val pause: Method,
    val resume: Method,
    val start: Method,
    val setVolume: Method,
    val engine: String,
    val playing: List<String>,
    val prepared: Method,
    val parked: String,
)

/**
 * The keys a play calls to reach [playInternal], a key in [player]: playInternal's own and those of
 * the player's static methods that call it, since 459 outlined the play's call into such a helper.
 */
internal fun playInternalCallers(player: ClassDef, playInternal: String): Set<String> =
    setOf(playInternal) + player.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null &&
            method.code().any { it.methodReference()?.key() == playInternal }
    }.map { it.key() }

/**
 * Finds [BackgroundPlaySites] before anything changes. The player is the class of playInternal.
 * Its pause is the one instance (String) method loading both [FRAGMENT_PAUSED] and
 * [SINGLE_TAP_PAUSED], and its stop the one (String, boolean) loading [UI_THREAD] and
 * [FRAGMENT_PAUSED]. The release is the one other (String) method calling the stop, and the play the
 * one other (String, boolean) calling playInternal (itself or through a static helper of the player's)
 * and loading [RESUME]. Whether it plays is the one
 * no-argument boolean of its own that both the pause and the stop ask, and the volume setter is the
 * (float, int) method clamping the volume with Math.max and Math.min. The engine field is the one of
 * the type the pause hands its reason to. Everything the extension calls or reads from outside the
 * player's package has to be public.
 */
internal fun findBackgroundPlaySites(): BackgroundPlaySites {
    val playInternal = findPlayInternal(PATCH)
    val player = playInternal.definingClass
    val playerClass = classDefBy(player)
    val instance = playerClass.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null }

    val pause = instance.single("a pause (String) loading \"$FRAGMENT_PAUSED\" and \"$SINGLE_TAP_PAUSED\"", player) {
        it.takes(STRING) && it.returnType == "V" && loadsString(it, FRAGMENT_PAUSED) && loadsString(it, SINGLE_TAP_PAUSED)
    }
    val stop = instance.single("a stop (String, boolean) loading \"$UI_THREAD\" and \"$FRAGMENT_PAUSED\"", player) {
        it.takes(STRING, "Z") && it.returnType == "V" && loadsString(it, UI_THREAD) && loadsString(it, FRAGMENT_PAUSED)
    }
    val release = instance.single("a release (String) calling the stop", player) { method ->
        method !== pause && method.takes(STRING) && method.returnType == "V" &&
            method.code().any { it.opcode == Opcode.INVOKE_VIRTUAL && it.methodReference()?.key() == stop.key() }
    }
    val playsInternal = playInternalCallers(playerClass, playInternal.key())
    val play = instance.single("a play (String, boolean) calling playInternal and loading \"$RESUME\"", player) { method ->
        method !== stop && method.takes(STRING, "Z") && method.returnType == "V" && loadsString(method, RESUME) &&
            method.code().any { it.methodReference()?.key() in playsInternal }
    }
    val setVolume = instance.single("a volume setter (float, int) clamping with Math.max and Math.min", player) { method ->
        method.takes("F", "I") && method.returnType == "V" && method.code().mapNotNull { it.methodReference()?.key() }
            .containsAll(listOf("Ljava/lang/Math;->max(FF)F", "Ljava/lang/Math;->min(FF)F"))
    }

    val asked = listOf(pause, stop).map { method ->
        method.code().filter { it.opcode == Opcode.INVOKE_VIRTUAL }.mapNotNull { it.methodReference() }
            .filter { it.definingClass == player && it.parameterTypes.isEmpty() && it.returnType == "Z" }
            .associateBy { it.key() }
    }
    val playing = asked[0].keys.intersect(asked[1].keys)
    val isPlaying = playing.singleOrNull()?.let { asked[0].getValue(it) }
        ?: throw PatchException("$PATCH: expected one ()boolean of $player both its pause and its stop ask, found ${playing.size}: $playing")

    // The pause hands its own reason on to the engine's pause, a (String) method of the engine's class.
    val reason = pause.parameterRegisterNumber(0)
    val engines = pause.code().filter { it.opcode == Opcode.INVOKE_VIRTUAL }.mapNotNull { instruction ->
        val call = instruction.methodReference() ?: return@mapNotNull null
        call.definingClass.takeIf {
            it != player && call.returnType == "V" && call.parameterTypes.map(Any::toString) == listOf(STRING) &&
                (instruction as FiveRegisterInstruction).registerD == reason
        }
    }.toSet()
    val engineType = engines.singleOrNull()
        ?: throw PatchException("$PATCH: expected the pause of $player to hand its reason to one engine, found ${engines.size}: $engines")
    val engineFields = playerClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == engineType }
    val engineField = engineFields.singleOrNull()
        ?: throw PatchException("$PATCH: expected one $engineType field in $player, found ${engineFields.size}")

    val activity = classDefByOrNull(IG_ACTIVITY) ?: throw PatchException("$PATCH: this build has no $IG_ACTIVITY")
    val leaveHint = activity.methods.singleOrNull {
        it.name == "onUserLeaveHint" && it.returnType == "V" && it.parameterTypes.isEmpty() && it.implementation != null
    } ?: throw PatchException("$PATCH: $IG_ACTIVITY has no onUserLeaveHint of its own")

    val isPlayingMethod = playerClass.methods.firstOrNull { it.key() == isPlaying.key() }
        ?: throw PatchException("$PATCH: ${isPlaying.key()} isn't declared in $player")
    val hidden = listOf(
        player to playerClass.accessFlags,
        pause.key() to pause.accessFlags,
        play.key() to play.accessFlags,
        isPlaying.key() to isPlayingMethod.accessFlags,
        "$player->${engineField.name}" to engineField.accessFlags,
    ).filter { !AccessFlags.PUBLIC.isSet(it.second) }.map { it.first }
    if (hidden.isNotEmpty()) throw PatchException("$PATCH: the extension can't reach ${hidden.joinToString()}, not public")

    return BackgroundPlaySites(
        player, playInternal, pause, stop, release, play, isPlaying, setVolume,
        "$player->${engineField.name}:$engineType", leaveHint, findStoryPlayer(player, engineType),
    )
}

/**
 * Finds [StoryPlayerSites]. The story player is the one class other than [player] that loads
 * [FRAGMENT_RESUMED], listens for audio focus and holds one [engineType] field. Its pause is the one
 * instance (String) method loading [FRAGMENT_PAUSED] and handing a reason to an engine (String)
 * method, its resume the one (String, boolean) loading [FRAGMENT_RESUMED], its start the one static
 * (player, String, boolean, boolean) loading [RESUME] and calling an engine (String, boolean)
 * method, and its volume setter the one (float, int) calling an engine (float) method. Whether it
 * plays is the engine field, up to two fields and a no-argument boolean its pause reads in a row. Its
 * prepared callback is the one instance (engine) method that keeps a new runnable whose run()
 * calls the start in a Runnable field of the player, and runs it from there ([parkedStart]).
 */
internal fun findStoryPlayer(player: String, engineType: String): StoryPlayerSites {
    val candidates = classesLoadingString(FRAGMENT_RESUMED).filter { story ->
        story.type != player && AUDIO_FOCUS_LISTENER in story.interfaces &&
            story.fields.count { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == engineType } == 1
    }
    val story = candidates.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one story player loading \"$FRAGMENT_RESUMED\" that listens for audio focus and holds a " +
            "$engineType, found ${candidates.size}: ${candidates.map { it.type }}",
    )
    val type = story.type
    val engineField = story.fields.single { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == engineType }
    val engine = "$type->${engineField.name}:$engineType"
    val (statics, instance) = story.methods.filter { it.implementation != null }.partition { AccessFlags.STATIC.isSet(it.accessFlags) }
    fun Method.callsEngine(vararg parameters: String) = code().any { instruction ->
        val call = instruction.methodReference()
        call != null && call.definingClass == engineType && call.returnType == "V" && call.parameterTypes.map(Any::toString) == parameters.toList()
    }

    val pause = instance.single("a story pause (String) loading \"$FRAGMENT_PAUSED\" that pauses the engine", type) {
        it.takes(STRING) && it.returnType == "V" && loadsString(it, FRAGMENT_PAUSED) && it.callsEngine(STRING)
    }
    val resume = instance.single("a story resume (String, boolean) loading \"$FRAGMENT_RESUMED\"", type) {
        it.takes(STRING, "Z") && it.returnType == "V" && loadsString(it, FRAGMENT_RESUMED)
    }
    val start = statics.single("a story start (player, String, boolean, boolean) loading \"$RESUME\" that starts the engine", type) {
        it.takes(type, STRING, "Z", "Z") && it.returnType == "V" && loadsString(it, RESUME) && it.callsEngine(STRING, "Z")
    }
    val setVolume = instance.single("a story volume setter (float, int) setting the engine's", type) {
        it.takes("F", "I") && it.returnType == "V" && it.callsEngine("F")
    }
    val prepared = instance.single("a story prepared callback ($engineType) keeping a start in a Runnable field", type) {
        it.takes(engineType) && it.returnType == "V" && parkedStart(it, type, start) != null
    }
    val parked = parkedStart(prepared, type, start)!!
    val playing = storyPlaying(pause, engine, engineType)

    val hidden = mutableListOf<String>()
    if (!AccessFlags.PUBLIC.isSet(story.accessFlags)) hidden += type
    for (method in listOf(pause, resume)) if (!AccessFlags.PUBLIC.isSet(method.accessFlags)) hidden += method.key()
    if (!AccessFlags.PUBLIC.isSet(engineField.accessFlags)) hidden += engine
    // The engine's own classes, where this build carries them.
    for (member in playing) {
        val owner = classDefByOrNull(member.substringBefore("->")) ?: continue
        if (!AccessFlags.PUBLIC.isSet(owner.accessFlags)) hidden += owner.type
        val flags = if (':' in member) {
            owner.fields.firstOrNull { "${it.definingClass}->${it.name}:${it.type}" == member }?.accessFlags
        } else {
            owner.methods.firstOrNull { it.key() == member }?.accessFlags
        }
        if (flags == null || !AccessFlags.PUBLIC.isSet(flags)) hidden += member
    }
    if (hidden.isNotEmpty()) throw PatchException("$PATCH: the extension can't reach ${hidden.distinct().joinToString()}, not public")

    return StoryPlayerSites(type, pause, resume, start, setVolume, engine, playing, prepared, parked)
}

/**
 * The Runnable field of [type] that [method] keeps a new runnable in and runs that same runnable
 * from, when the runnable's run() calls [start]: the story player's prepared callback, which skips
 * the run and leaves the start in the field while the player is paused. Null for any other method,
 * and for a runnable whose class isn't among the classes patched, since its run() can't be read.
 */
private fun parkedStart(method: Method, type: String, start: Method): String? {
    val code = method.code()
    val self = method.localRegisterCount()
    for ((at, instruction) in code.withIndex()) {
        if (instruction.opcode != Opcode.NEW_INSTANCE) continue
        val made = (instruction as OneRegisterInstruction).registerA
        val runnable = (instruction as ReferenceInstruction).reference.toString()
        val rest = code.drop(at + 1)
        val kept = rest.firstOrNull { next ->
            next.opcode == Opcode.IPUT_OBJECT && (next as TwoRegisterInstruction).registerA == made && next.registerB == self
        }?.fieldReference()?.takeIf { it.definingClass == type && it.type == RUNNABLE } ?: continue
        val runs = rest.any { next ->
            val call = next.methodReference()
            (next.opcode == Opcode.INVOKE_VIRTUAL || next.opcode == Opcode.INVOKE_INTERFACE) && call != null &&
                call.name == "run" && call.parameterTypes.isEmpty() && call.returnType == "V" &&
                (next as FiveRegisterInstruction).registerCount == 1 && next.registerC == made
        }
        if (!runs) continue
        val run = classDefByOrNull(runnable)?.methods?.firstOrNull { it.name == "run" && it.parameterTypes.isEmpty() && it.returnType == "V" }
        if (run == null || run.code().none { it.methodReference()?.key() == start.key() }) continue
        return kept.key()
    }
    return null
}

/** Whether a try block covers instruction [index] of this method. */
private fun Method.insideTry(index: Int): Boolean {
    val implementation = implementation ?: return false
    val address = implementation.instructions.take(index).sumOf { it.codeUnits }
    return implementation.tryBlocks.any { address >= it.startCodeAddress && address < it.startCodeAddress + it.codeUnitCount }
}

/**
 * The fields and the call the story player's [pause] reads in a row to know whether the video
 * plays, starting from [engine], a field of [engineType]: up to two fields, each read off what the
 * one before read, then a no-argument boolean of the last one's type. Up to 457 the pause walks two
 * of the engine's fields itself, and from 458 it asks the engine, which walks them. The longest
 * walk the pause makes is the one taken, and every read that long must agree.
 */
private fun storyPlaying(pause: Method, engine: String, engineType: String): List<String> {
    val code = pause.code().filter { it.opcode != Opcode.IF_EQZ && it.opcode != Opcode.IF_NEZ }
    fun walks(fields: Int) = code.indices.mapNotNull { at ->
        val read = code[at] as? TwoRegisterInstruction ?: return@mapNotNull null
        if (code[at].opcode != Opcode.IGET_OBJECT || code[at].fieldKey() != engine) return@mapNotNull null
        var holder = read.registerA
        var holderType = engineType
        val walked = mutableListOf<String>()
        for (step in 1..fields) {
            val next = code.getOrNull(at + step)?.takeIf { it.opcode == Opcode.IGET_OBJECT } as? TwoRegisterInstruction ?: return@mapNotNull null
            val field = next.fieldReference() ?: return@mapNotNull null
            if (next.registerB != holder || field.definingClass != holderType) return@mapNotNull null
            holder = next.registerA
            holderType = field.type
            walked += field.key()
        }
        val ask = code.getOrNull(at + fields + 1)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL } as? FiveRegisterInstruction ?: return@mapNotNull null
        val call = ask.methodReference() ?: return@mapNotNull null
        if (ask.registerC != holder || call.definingClass != holderType || call.parameterTypes.isNotEmpty() || call.returnType != "Z") {
            return@mapNotNull null
        }
        walked + call.key()
    }.distinct()
    val chains = (2 downTo 0).map { walks(it) }.firstOrNull { it.isNotEmpty() } ?: emptyList()
    return chains.singleOrNull()
        ?: throw PatchException("$PATCH: expected the story pause ${pause.key()} to ask its engine one way whether it plays, found ${chains.size}: $chains")
}

/**
 * Puts the hooks in, each first in its method after the hooks other patches put first there: the
 * pauses and the stop return at once when [HOLD] says to, the release when [RELEASING] does,
 * playInternal and the story start tell [STARTED_PLAYING], the volume setters tell [VOLUME] what
 * they were asked for, the activity's leave hint tells [LEAVING], and the story player's prepared
 * callback tells [STORY_PREPARED] as it returns ([tellPrepared]). Then fills the extension's
 * stubs, which ask whether a player plays, pause, play and release it, and read its engine.
 *
 * Resume long videos puts its stopped hook first in the pause and the stop, and Tap to play its
 * start guard first in playInternal, and their contracts want them first. Going in after them
 * leaves the same code whichever patch runs first.
 */
internal fun keepPlayingInBackground(sites: BackgroundPlaySites) {
    val story = sites.story
    for (method in listOf(sites.pause, sites.stop, sites.release, story.pause)) {
        val hook = if (method === sites.release) RELEASING else HOLD
        mutable(method).apply {
            requireLocals(PATCH, 1)
            addAfterLeadingHooks(
                """
                    invoke-static/range { p0 .. p1 }, $hook
                    move-result v0
                    if-eqz v0, :start
                    return-void
                """,
                guard = true,
            )
        }
    }
    mutable(sites.playInternal).addAfterLeadingHooks("invoke-static/range { p0 .. p0 }, $STARTED_PLAYING")
    mutable(story.start).addAfterLeadingHooks("invoke-static/range { p0 .. p0 }, $STARTED_PLAYING")
    mutable(sites.setVolume).addAfterLeadingHooks("invoke-static/range { p0 .. p1 }, $VOLUME")
    mutable(story.setVolume).addAfterLeadingHooks("invoke-static/range { p0 .. p1 }, $VOLUME")
    mutable(sites.leaveHint).addAfterLeadingHooks("invoke-static/range { p0 .. p0 }, $LEAVING")
    tellPrepared(story)

    val player = sites.player
    val asked = story.playing.last()
    val walk = story.playing.dropLast(1).joinToString("\n") { "iget-object p0, p0, $it\nif-eqz p0, :no" }
    fillStub(
        BACKGROUND_PLAY, "playing", "Z", 2,
        """
            instance-of v0, p0, $player
            if-eqz v0, :story
            check-cast p0, $player
            invoke-virtual { p0 }, ${sites.isPlaying.key()}
            move-result v0
            return v0
            :story
            instance-of v0, p0, ${story.type}
            if-eqz v0, :answer
            check-cast p0, ${story.type}
            iget-object p0, p0, ${story.engine}
            if-eqz p0, :no
            $walk
            invoke-virtual { p0 }, $asked
            move-result v0
            return v0
            :no
            const/4 v0, 0x0
            :answer
            return v0
        """,
    )
    fillStub(
        BACKGROUND_PLAY, "pause", "V", 2,
        """
            instance-of v0, p0, $player
            if-eqz v0, :story
            check-cast p0, $player
            const-string v0, "$FRAGMENT_PAUSED"
            invoke-virtual { p0, v0 }, ${sites.pause.key()}
            return-void
            :story
            instance-of v0, p0, ${story.type}
            if-eqz v0, :done
            check-cast p0, ${story.type}
            const-string v0, "$FRAGMENT_PAUSED"
            invoke-virtual { p0, v0 }, ${story.pause.key()}
            :done
            return-void
        """,
    )
    fillStub(
        BACKGROUND_PLAY, "play", "V", 3,
        """
            instance-of v0, p0, $player
            if-eqz v0, :story
            check-cast p0, $player
            const-string v0, "$RESUME"
            const/4 v1, 0x0
            invoke-virtual { p0, v0, v1 }, ${sites.play.key()}
            return-void
            :story
            instance-of v0, p0, ${story.type}
            if-eqz v0, :done
            check-cast p0, ${story.type}
            const-string v0, "$FRAGMENT_RESUMED"
            const/4 v1, 0x0
            invoke-virtual { p0, v0, v1 }, ${story.resume.key()}
            :done
            return-void
        """,
    )
    fillStub(
        BACKGROUND_PLAY, "release", "V", 3,
        """
            instance-of v0, p0, $player
            if-eqz v0, :done
            check-cast p0, $player
            invoke-virtual { p0, p1 }, ${sites.release.key()}
            :done
            return-void
        """,
        parameters = listOf(OBJECT, STRING),
    )
    fillStub(
        BACKGROUND_PLAY, "engine", OBJECT, 2,
        """
            instance-of v0, p0, $player
            if-eqz v0, :story
            check-cast p0, $player
            iget-object v0, p0, ${sites.engine}
            return-object v0
            :story
            instance-of v0, p0, ${story.type}
            if-nez v0, :engine
            const/4 v0, 0x0
            return-object v0
            :engine
            check-cast p0, ${story.type}
            iget-object v0, p0, ${story.engine}
            return-object v0
        """,
    )
}

/**
 * Has the story player's prepared callback tell [STORY_PREPARED] right before each of its returns,
 * with the player and what its [StoryPlayerSites.parked] field holds then. The returns come after
 * the callback lets go of its lock, outside every try block, and a jump onto one runs the call too.
 */
private fun tellPrepared(story: StoryPlayerSites) {
    val prepared = story.prepared
    val returns = prepared.code().withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
    if (returns.isEmpty()) throw PatchException("$PATCH: the story prepared callback ${prepared.key()} has no return-void")
    val covered = returns.filter { prepared.insideTry(it) }
    if (covered.isNotEmpty()) {
        throw PatchException("$PATCH: the story prepared callback ${prepared.key()} returns inside a try block at $covered")
    }
    prepared.requireThisIntact(PATCH, returns)
    mutable(prepared).apply {
        requireLocals(PATCH, 2)
        val now = implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        if (now != returns) throw PatchException("$PATCH: another patch changed the story prepared callback ${prepared.key()}")
        for (at in returns.reversed()) {
            addInstructionsAtControlFlowLabel(
                at,
                """
                    move-object/from16 v0, p0
                    iget-object v1, v0, ${story.parked}
                    invoke-static { v0, v1 }, $STORY_PREPARED
                """,
            )
        }
    }
}

/**
 * Declares the extension's media service in [manifest], not exported, for media playback, and asks
 * for the two foreground service permissions it needs when the manifest doesn't already. Instagram
 * 460 asks for both itself, so on it only the service is new. Run twice, it changes nothing more.
 */
internal fun addBackgroundPlayService(manifest: Document) {
    val root = manifest.documentElement
    val applications = root.elements("application")
    val application = applications.singleOrNull()
        ?: throw PatchException("$PATCH: expected one application in the manifest, found ${applications.size}")
    val asked = root.elements("uses-permission").mapTo(HashSet()) { it.getAttribute("android:name") }
    for (permission in SERVICE_PERMISSIONS.filter { it !in asked }) {
        root.insertBefore(manifest.createElement("uses-permission").apply { setAttribute("android:name", permission) }, application)
    }
    if (application.elements("service").any { it.getAttribute("android:name") == BACKGROUND_PLAY_SERVICE }) return
    application.appendChild(
        manifest.createElement("service").apply {
            setAttribute("android:name", BACKGROUND_PLAY_SERVICE)
            setAttribute("android:exported", "false")
            setAttribute("android:foregroundServiceType", "mediaPlayback")
        },
    )
}

private fun Element.elements(tag: String): List<Element> =
    (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

internal fun mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single { it.key() == method.key() }

/** What a hook another patch put first may load its arguments with before its call. */
private val LEADING_LOADS = setOf(
    Opcode.IGET, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN, Opcode.IGET_WIDE,
    Opcode.SGET, Opcode.SGET_OBJECT, Opcode.SGET_BOOLEAN,
    Opcode.INSTANCE_OF, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_STRING,
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)

private val LEADING_RESULTS = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)

/**
 * Where the hooks other patches put first in this method end: past each call into a HushGram
 * extension at the top, with the loads before it, its move-result, and the branch and return-void
 * of a guard. Loads after the last call are the method's own, so they stay after.
 */
private fun MutableMethod.afterLeadingHooks(): Int {
    val code = implementation?.instructions?.toList() ?: emptyList()
    var end = 0
    var index = 0
    while (index < code.size) {
        val instruction = code[index]
        val call = instruction.methodReference()
        if ((instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
            call != null && call.definingClass.startsWith(EXTENSION_ROOT)
        ) {
            index++
            if (index < code.size && code[index].opcode in LEADING_RESULTS) {
                index++
                if (index + 1 < code.size && (code[index].opcode == Opcode.IF_EQZ || code[index].opcode == Opcode.IF_NEZ) &&
                    code[index + 1].opcode == Opcode.RETURN_VOID
                ) {
                    index += 2
                }
            }
            end = index
        } else if (instruction.opcode in LEADING_LOADS) {
            index++
        } else {
            break
        }
    }
    return end
}

/**
 * Puts [smali] in after [afterLeadingHooks]. A [guard]'s `:start` lands on what came next, the
 * method's own code, and a jump an earlier guard made past itself onto that code lands on [smali]
 * instead, so its path still runs the hook.
 */
internal fun MutableMethod.addAfterLeadingHooks(smali: String, guard: Boolean = false) {
    val at = afterLeadingHooks()
    val code = implementation!!
    val before = code.instructions.size
    if (guard) addInstructions(at, smali, ExternalLabel("start", getInstruction(at))) else addInstructions(at, smali)
    if (at == 0) return
    val next = at + code.instructions.size - before
    for (index in 0 until at) {
        val jump = code.instructions[index] as? BuilderInstruction21t ?: continue
        if (jump.target.location.index != next) continue
        code.replaceInstruction(index, BuilderInstruction21t(jump.opcode, jump.registerA, code.newLabelForIndex(at)))
    }
}

private fun List<Method>.single(what: String, player: String, wanted: (Method) -> Boolean): Method {
    val found = filter(wanted)
    return found.singleOrNull()
        ?: throw PatchException("$PATCH: expected $what in $player, found ${found.size}${found.joinToString(prefix = ": ") { it.name }.takeIf { found.isNotEmpty() }.orEmpty()}")
}

private fun Method.takes(vararg types: String) = parameterTypes.map(Any::toString) == types.toList()

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun Instruction.methodReference() = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference() = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.fieldKey() = fieldReference()?.key()

private fun FieldReference.key() = "$definingClass->$name:$type"

internal fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun MethodReference.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
