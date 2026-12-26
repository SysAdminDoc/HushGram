/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.media.PlayerStep
import app.morphe.patches.instagram.media.valuePath
import app.morphe.patches.instagram.media.walk
import app.morphe.patches.instagram.media.taptoplay.CLIPS_PAUSE
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.FUNCTION0
import app.morphe.patches.instagram.media.taptoplay.pausePathStart
import app.morphe.patches.instagram.media.taptoplay.reelsPlayerPause
import app.morphe.patches.instagram.media.taptoplay.reelsTap
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.speed.RESUME_PLAYER_TRACE
import app.morphe.patches.instagram.reels.speed.reelsResumePlayers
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
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Control taps and volume on Reels"
internal const val REEL_TAP_AND_VOLUME = "$EXTENSION_PACKAGE/reels/ReelTapAndVolume;"
internal const val MUTE_INSTEAD_OF_PAUSE = "$REEL_TAP_AND_VOLUME->muteInsteadOfPause()Z"
internal const val KEEP_PLAYING = "$REEL_TAP_AND_VOLUME->keepPlaying()Z"

/** Every touch on IgFragmentActivity, for Keep playing's tap on the play icon over a reel (#554). */
internal const val PLAY_ICON_TOUCH = "$REEL_TAP_AND_VOLUME->touch(Landroid/app/Activity;Landroid/view/MotionEvent;)V"
internal const val KEEP_MUTED = "$REEL_TAP_AND_VOLUME->keepMuted(II)Z"

/** The speaker icon's (#608): the controller about to start a reel, and the icon's redraw. */
internal const val SPEAKER_RESUMING = "$REEL_TAP_AND_VOLUME->resuming(Ljava/lang/Object;)V"
internal const val SPEAKER_REFRESH = "$EXTENSION_PACKAGE/download/ReelMuteButton;->refresh()V"

/** The extension's stubs the patch fills for the speaker icon: the toggle's call and the sound state's read. */
internal const val TOGGLE_AUDIO_STUB = "toggleAudio"
internal const val AUDIO_ON_STUB = "audioOn"

/**
 * What the Reels controller's volume runnable logs when AudioManager refuses the key's adjustment,
 * which only that runnable loads. Instagram 456 dropped its onVolumeAdjustedByUser purge marker.
 */
internal const val VOLUME_FAILED = "Failed to set the volume"

/**
 * The Reels audio toggle, the method the audio button calls: the one method of the controller (the
 * class of [reelsPlayerPause]) that flips the session's sound, a static taking the session and
 * returning its audio state, a no-argument boolean asked of that state, an xor with 1, then a boolean
 * setter on it. Instagram 456 dropped the toggle's purge marker, so its shape names it. [refuse] stops
 * the patch.
 */
internal fun BytecodePatchContext.reelsAudioToggle(refuse: (String) -> Nothing): Method {
    val pause = reelsPlayerPause { refuse("the Reels audio toggle: $it") }
    val toggles = classDefBy(pause.definingClass).methods.filter { method ->
        val code = method.code()
        code.indices.any { flipsSessionSound(code, it) }
    }
    return toggles.singleOrNull()
        ?: refuse("the Reels audio toggle: expected one method of ${pause.definingClass} flipping the session's sound, found ${toggles.size}")
}

/** Whether [code] flips the session's sound state starting at [at] ([soundFlipAt]). */
private fun flipsSessionSound(code: List<Instruction>, at: Int): Boolean = soundFlipAt(code, at) != null

/**
 * A flip of the session's sound state: [factory] the static taking the session and answering its
 * audio state, [ask] the state's no-argument boolean, [set] its boolean setter handed the opposite,
 * which [flipped] holds when it's called.
 */
internal class SoundFlip(val factory: MethodReference, val ask: MethodReference, val set: MethodReference, val flipped: Int)

/**
 * The flip of the session's sound state starting at [at], or null: the static taking the session,
 * the state it answers asked whether sound is on, then the state's boolean setter handed the
 * opposite. Up to 457 the ask comes right after the static and an xor with 1 makes the opposite.
 * 458 asks a few steps later and branches instead: a yes jumps straight to the setter with the
 * register still 0, a no loads 1 first (084h.A1X on 386421780).
 */
internal fun soundFlipAt(code: List<Instruction>, at: Int): SoundFlip? {
    val factory = code[at].methodReference() ?: return null
    if (code[at].opcode != Opcode.INVOKE_STATIC || factory.parameterTypes.map(Any::toString) != listOf(USER_SESSION)) return null
    val stateType = factory.returnType
    if (code.getOrNull(at + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) return null
    val state = (code[at + 1] as OneRegisterInstruction).registerA
    val askAt = (at + 2..minOf(code.lastIndex, at + 14)).firstOrNull { index ->
        code[index].opcode == Opcode.INVOKE_VIRTUAL && (code[index] as FiveRegisterInstruction).registerC == state &&
            code[index].methodReference()?.let { it.definingClass == stateType && it.returnType == "Z" && it.parameterTypes.isEmpty() } == true
    } ?: return null
    if ((at + 2 until askAt).any { code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == state }) return null
    if (code.getOrNull(askAt + 1)?.opcode != Opcode.MOVE_RESULT) return null
    val answer = (code[askAt + 1] as OneRegisterInstruction).registerA
    val next = code.getOrNull(askAt + 2) ?: return null
    val flipped: Int
    val setAt: Int
    if (next.opcode == Opcode.XOR_INT_LIT8 && (next as NarrowLiteralInstruction).narrowLiteral == 1 &&
        (next as TwoRegisterInstruction).registerB == answer
    ) {
        flipped = next.registerA
        setAt = askAt + 3
    } else if (next.opcode == Opcode.IF_NEZ && (next as OneRegisterInstruction).registerA == answer &&
        code.getOrNull(askAt + 3)?.opcode == Opcode.CONST_4 && (code[askAt + 3] as NarrowLiteralInstruction).narrowLiteral == 1
    ) {
        // The yes lands on the setter itself, past the 1.
        val units = code.take(askAt + 4).sumOf { it.codeUnits }
        val branchAt = code.take(askAt + 2).sumOf { it.codeUnits }
        if (branchAt + (next as OffsetInstruction).codeOffset != units) return null
        flipped = (code[askAt + 3] as OneRegisterInstruction).registerA
        setAt = askAt + 4
    } else {
        return null
    }
    val set = code.getOrNull(setAt)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL } ?: return null
    val sets = set.methodReference() ?: return null
    val call = set as FiveRegisterInstruction
    if (sets.definingClass != stateType || sets.returnType != "V" ||
        sets.parameterTypes.map(Any::toString).let { it != listOf("Z") && it != listOf("Z", "Z") }
    ) {
        return null
    }
    if (call.registerC != state || call.registerD != flipped) return null
    return SoundFlip(factory, code[askAt].methodReference()!!, sets, flipped)
}

/** The reason the audio button hands the toggle, which the tap hands it too. */
private const val BUTTON_REASON = -3

private const val OBJECT = "Ljava/lang/Object;"

private const val MOTION_EVENT = "Landroid/view/MotionEvent;"

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Lets you choose what a tap on a reel does, and keeps a reel muted on the volume keys.
 *
 * Instagram 450 sends a single tap on a reel to its pause and mute navigator's tap method
 * ([reelsTap]), which resumes a reel you paused and otherwise takes its [CLIPS_PAUSE] path and
 * pauses the one that is playing. The patch asks the extension at the start of that pause path
 * whether to mute instead. A yes calls the Reels controller's audio toggle ([reelsAudioToggle]), the
 * one the audio button calls, and returns, so the reel keeps playing with its sound turned off or on.
 * A no goes on to the pause as before, so Instagram's default and Pause are Instagram's own tap.
 * Keep playing still lets a tap on the play icon over a reel pause it: every touch on
 * IgFragmentActivity goes to the extension first, which notes one that lands on the icon (#554).
 * The same touches tell the extension when each gesture ended, so a long press on a reel that
 * arrives after its finger lifted or moved away returns before Instagram acts on it (#992).
 * Instagram's read of its own Captions setting asks the extension first, which answers on while the
 * reel on screen plays with its sound off and the switch for that is on (#1185, [findCaptionsRead]).
 * The feed's sound setter tells the extension each time a feed video's sound goes off or on, and the
 * extension turns that video's captions on or off through its player ([findFeedCaptionsSite]).
 *
 * Found and checked before anything changes: a build that differs stops the patch naming what it
 * couldn't find.
 */
@Suppress("unused")
val reelTapAndVolumePatch = bytecodePatch(
    name = "Control taps and volume on Reels",
    description = "Lets you choose what a single tap on a reel does: Instagram's default, pause, mute, or keep playing. " +
        "Can also keep a reel muted when you press volume up. Both start at Instagram's behavior. " +
        "Choose them in HushGram settings > Playback.",
) {
    category("Playback")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("reelTapAndVolume")
        // Both sites are found before anything changes, so a build missing one changes nothing.
        val tapSite = findReelTapSite()
        val volumeSite = findVolumeSite()
        val speakerSite = findSpeakerSite(tapSite, volumeSite)
        val touch = findPlayIconTouch()
        // The long press buttons (#943) are optional: a build whose sheet the patch can't read keeps Instagram's sheet.
        val longPress = findLongPressButtons()
        // They hold the reel still while they show through the controller the speaker icon's hook hands over.
        val longPressPause = if (longPress != null && speakerSite != null) findLongPressPause() else null
        // They take a hold in the reel's middle third where Instagram's server makes every hold 2x (#1267).
        val holdEdge = if (longPress != null) findReelHoldEdge() else null
        // A reel's long press is checked against the finger (#992) only where the touch hook sees every gesture.
        val longPresses = if (touch != null) findReelLongPress() else null
        // Sliding onto a row of Instagram's long press sheet (#1126) needs the touch hook's moves and lift too.
        val sheetSlide = if (touch != null) findLongPressSheetView() else null
        // Captions while the sound is off (#1185) read the sound through the stub the speaker icon's hook fills.
        val captionsRead = if (speakerSite != null) findCaptionsRead() else null
        // Feed videos (#1185) read that switch only as they bind, so the feed's sound setter turns their captions.
        val feedCaptions = if (captionsRead != null) findFeedCaptionsSite() else null
        applyReelTap(tapSite)
        applyKeepMuted(volumeSite)
        speakerSite?.let { applySpeaker(it) }
        touch?.let { applyPlayIconTouch(it) }
        longPress?.let { applyLongPressButtons(it) }
        longPressPause?.let { applyLongPressPause(it) }
        holdEdge?.let { applyReelHoldEdge(it) }
        longPresses?.let { applyReelLongPress(it) }
        sheetSlide?.let { applyLongPressSheetSlide(it) }
        captionsRead?.let { applyMutedCaptions(it) }
        if (captionsRead != null && feedCaptions != null) applyFeedCaptions(feedCaptions, captionsRead)
        enableStatus("reelTapAndVolume")
    }
}

/**
 * The Reels tap, the index where its pause path begins past the string it loads, and what the muting
 * call needs: the tap's field handing over the controller, the controller, its audio toggle, and the
 * two locals the hook may borrow there.
 */
internal class ReelTapSite(
    val tap: Method,
    val index: Int,
    val supplier: FieldReference,
    val controller: String,
    val toggle: Method,
    val scratch: List<Int>,
)

/**
 * The volume runnable, the index where its unmute starts, the field holding the
 * direction it gave AudioManager, and the local the hook may borrow there.
 */
internal class VolumeSite(
    val run: Method,
    val index: Int,
    val direction: FieldReference,
    val scratch: List<Int>,
    val audio: AudioState,
)

/**
 * How Instagram's own audio button reads whether Reels sound is on. [controllerField] is the runnable's
 * field holding the controller, [sessionField] the controller's field holding the user session,
 * [state] the static that hands that session's audio state over, and [isOn] the question the audio
 * toggle asks it before flipping it.
 */
internal class AudioState(
    val controllerField: FieldReference,
    val sessionField: FieldReference,
    val state: MethodReference,
    val isOn: MethodReference,
    val player: PlayerAudio,
)

/**
 * The state the audio toggle reads first, while the current reel has a player: the controller's
 * [currentList] (a no-argument call on the controller) hands over a list, [indexOf] gives the current
 * position, [holderAt] the view holder there, the controller's [factoryField] holds what [playerFor]
 * turns that holder into a player, [stateOf] gives the player's audio state, and [flag] is its sound-on
 * boolean. [stateOf] is an interface call when [stateOfInterface] is set. On 454 there's no [indexOf]:
 * the list (an interface, so [holderInterface]) hands over its current holder from a call taking nothing.
 * Some 454 builds keep [indexOf] but answer the list as an interface, cast to [listCast] before it's asked.
 * 457's player, a [playerType], has no [stateOf]: its one implementation holds the state, reached
 * through the casts and fields of [statePath]. 458 doesn't read the state off the player [playerFor]
 * made: the controller's [resolverField] holds what [resolve] turns that player into the one to ask,
 * the same player or a paired reel's. Both are null up to 457.
 */
internal class PlayerAudio(
    val currentList: MethodReference,
    val indexOf: MethodReference?,
    val holderAt: MethodReference,
    val holderInterface: Boolean,
    val listCast: String?,
    val factoryField: FieldReference,
    val playerFor: MethodReference,
    val stateOf: MethodReference?,
    val stateOfInterface: Boolean,
    val playerType: String,
    val statePath: List<PlayerStep>,
    val flag: FieldReference,
    val resolverField: FieldReference? = null,
    val resolve: MethodReference? = null,
) {
    /**
     * The smali handing the player in [player] to 458's resolver, read into [scratch] off the
     * controller in [controller], and keeping its answer in [player]. A missing resolver or a null
     * answer jumps to [none]. Nothing up to 457.
     */
    fun toResolved(player: String, scratch: String, controller: String, none: String): String = resolve?.let { call ->
        listOf(
            "iget-object $scratch, $controller, $resolverField", "if-eqz $scratch, $none",
            "invoke-virtual { $scratch, $player }, $call", "move-result-object $player", "if-eqz $player, $none",
        ).joinToString("\n", postfix = "\n")
    } ?: ""

    /** The smali taking [register] from the player to its audio state, jumping to [none] when that's null. */
    fun toState(register: String, none: String): String = stateOf?.let { call ->
        "${if (stateOfInterface) "invoke-interface" else "invoke-virtual"} { $register }, $call\n" +
            "move-result-object $register\nif-eqz $register, $none\n"
    } ?: ((if (statePath.firstOrNull()?.type != null) "" else "check-cast $register, $playerType\n") + statePath.walk(register, none))
}

private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * The tap is [reelsTap], and the audio toggle [reelsAudioToggle], an instance `(I)V` or `(IZ)V` the
 * tap's code can call. The tap loads [CLIPS_PAUSE] once, as the target of one
 * branch, and the hook goes in the straight line right after that load, where nothing jumps. The tap
 * reaches the controller through one Function0 field of its own, whose answer it casts to the
 * toggle's class, and still holds `this` there.
 */
internal fun BytecodePatchContext.findReelTapSite(): ReelTapSite {
    val tap = reelsTap(reelsPlayerPause { refuse("the Reels tap: $it") }) { refuse("the Reels tap: $it") }
    val toggle = reelsAudioToggle(::refuse)
    val where = "${tap.definingClass}->${tap.name}"
    if (AccessFlags.STATIC.isSet(tap.accessFlags) || tap.returnType != "V") refuse("$where isn't an instance method returning nothing")
    val controller = toggle.definingClass
    val toggleParameters = toggle.parameterTypes.map(Any::toString)
    if (AccessFlags.STATIC.isSet(toggle.accessFlags) || !AccessFlags.PUBLIC.isSet(toggle.accessFlags) || toggle.returnType != "V" ||
        toggleParameters != listOf("I") && toggleParameters != listOf("I", "Z")
    ) {
        refuse("$controller->${toggle.name}, the audio toggle, isn't a public instance void (int) or (int, boolean)")
    }
    val controllerPublic = classDefBy(controller).let { AccessFlags.PUBLIC.isSet(it.accessFlags) }
    if (!controllerPublic && controller.substringBeforeLast('/') != tap.definingClass.substringBeforeLast('/')) {
        refuse("$controller isn't public, so $where can't call its audio toggle")
    }

    val code = tap.code()
    // 456.1 asks a string pool for it, so the load runs from the pool's number to the call's move-result.
    // 460 loads it no more, and its pause path starts by reading a static.
    val load = pausePathStart(tap) ?: refuse("$where doesn't load \"$CLIPS_PAUSE\" once")
    val branches = code.indices.filter { code[it].opcode == Opcode.IF_EQZ && code.target(it) == load.first }
    if (branches.size != 1) refuse("expected one branch to the pause path of $where, found ${branches.size}")
    val index = load.last + 1
    if (index !in code.indices) refuse("$where ends on its load of \"$CLIPS_PAUSE\"")
    if (index in tap.jumpTargets()) refuse("something in $where jumps to the instruction after its load of \"$CLIPS_PAUSE\"")

    val suppliers = code.indices.mapNotNull { at ->
        val field = code[at].fieldReference() ?: return@mapNotNull null
        if (code[at].opcode != Opcode.IGET_OBJECT || field.definingClass != tap.definingClass || field.type != FUNCTION0) return@mapNotNull null
        val invoked = code.getOrNull(at + 1)?.methodReference()
        val cast = code.getOrNull(at + 3)
        if (invoked?.definingClass != FUNCTION0 || cast?.opcode != Opcode.CHECK_CAST ||
            ((cast as ReferenceInstruction).reference as TypeReference).type != controller
        ) return@mapNotNull null
        field
    }.distinctBy { it.toString() }
    val supplier = suppliers.singleOrNull() ?: refuse("expected one field of $where handing over $controller, found ${suppliers.size}")

    // The hook reads the supplier from `this` with an iget, so `this` must sit at or below v15 and be intact.
    if (tap.localRegisterCount() > 15) refuse("$where keeps this past v15")
    tap.requireThisIntact(PATCH, listOf(index))
    val scratch = tap.freeLocalsAt(PATCH, index, 3)
    return ReelTapSite(tap, index, supplier, controller, toggle, scratch)
}

/**
 * At the start of the tap's pause path: ask [MUTE_INSTEAD_OF_PAUSE], and on a yes toggle the
 * controller's audio and return. On a no ask [KEEP_PLAYING], and on a yes return with the reel
 * still playing. A no to both falls through to the pause.
 */
internal fun BytecodePatchContext.applyReelTap(site: ReelTapSite) {
    val (first, second, third) = site.scratch
    val toggle = when (site.toggle.parameterTypes.map(Any::toString)) {
        listOf("I") -> "invoke-virtual { v$first, v$second }, ${site.controller}->${site.toggle.name}(I)V"
        listOf("I", "Z") -> """
            const/4 v$third, 0x1
            invoke-virtual { v$first, v$second, v$third }, ${site.controller}->${site.toggle.name}(IZ)V
        """.trimIndent()
        else -> refuse("${site.controller}->${site.toggle.name} takes ${site.toggle.parameterTypes}, not an int or an int and a boolean")
    }
    mutable(site.tap).apply {
        addInstructionsWithLabels(
            site.index,
            """
                invoke-static { }, $MUTE_INSTEAD_OF_PAUSE
                move-result v$first
                if-eqz v$first, :keep_playing
                iget-object v$first, p0, ${site.supplier}
                invoke-interface { v$first }, $FUNCTION0->invoke()$OBJECT
                move-result-object v$first
                check-cast v$first, ${site.controller}
                const/4 v$second, $BUTTON_REASON
                $toggle
                return-void
                :keep_playing
                invoke-static { }, $KEEP_PLAYING
                move-result v$first
                if-eqz v$first, :pause
                return-void
            """,
            ExternalLabel("pause", getInstruction(site.index)),
        )
    }
}

/**
 * The volume runnable is the one method loading [VOLUME_FAILED], a `run()V`. It adjusts the stream
 * volume first, giving AudioManager an int it reads from one field of its own class, then runs the
 * controller's unmute (onVolumeAdjustedByUser), which starts with a static of the controller taking
 * only the controller. The hook goes right before that call, past the adjustment, where nothing jumps,
 * so the key still does its work and only the unmute can be skipped.
 */
internal fun BytecodePatchContext.findVolumeSite(): VolumeSite {
    val runs = classesLoadingString(VOLUME_FAILED).sortedBy { it.type }.flatMap { it.methods }.filter { loadsString(it, VOLUME_FAILED) }
    val run = runs.singleOrNull() ?: refuse("the volume runnable: expected one method loading \"$VOLUME_FAILED\", found ${runs.size}")
    val where = "${run.definingClass}->${run.name}"
    if (run.name != "run" || run.returnType != "V" || run.parameterTypes.isNotEmpty() || AccessFlags.STATIC.isSet(run.accessFlags)) {
        refuse("$where isn't an instance run()V")
    }
    val code = run.code()
    val adjusts = code.indices.filter { code[it].methodReference()?.let { call -> call.name == "adjustStreamVolume" && call.definingClass == AUDIO_MANAGER } == true }
    val adjust = adjusts.singleOrNull() ?: refuse("$where doesn't call AudioManager.adjustStreamVolume once")
    val call = code[adjust] as FiveRegisterInstruction
    if (call.registerCount != 4) refuse("$where gives adjustStreamVolume an unexpected number of registers")
    val directionRegister = call.registerE
    // The direction register is loaded by the nearest write before the call, which must be an iget of this class's int.
    val load = (adjust - 1 downTo 0).firstOrNull { at ->
        (code[at] as? com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction)?.registerA == directionRegister
    } ?: refuse("$where never loads the direction it gives adjustStreamVolume")
    val direction = code[load].fieldReference()
    if (code[load].opcode != Opcode.IGET || direction == null || direction.definingClass != run.definingClass || direction.type != "I") {
        refuse("$where doesn't take the direction from an int field of its own")
    }
    // The unmute starts with the first static of the controller taking only the controller.
    val controller = reelsAudioToggle(::refuse).definingClass
    val starts = code.indices.filter { at ->
        code[at].opcode == Opcode.INVOKE_STATIC && code[at].methodReference()?.let {
            it.definingClass == controller && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(controller)
        } == true
    }
    val index = starts.firstOrNull() ?: refuse("$where never starts the unmute with a static of $controller taking it")
    if (adjust > index) refuse("$where adjusts the volume after it starts the unmute")
    if (index in run.jumpTargets()) refuse("something in $where jumps to the start of the unmute")
    run.requireThisIntact(PATCH, listOf(index))
    // 453's runnable keeps this at v17, so the hook copies it into a low local before reading fields.
    val scratch = run.freeLocalsAt(PATCH, index, 3)
    val audio = findAudioState(run, code)
    return VolumeSite(run, index, direction, scratch, audio)
}

/**
 * The audio toggle ([reelsAudioToggle]) flips the reels' sound by taking the user session's audio state
 * object, asking it whether sound is on, and setting its opposite: a static taking the session and
 * returning the state, a no-argument boolean on the state, an xor with 1, then a boolean setter on the
 * state. The volume runnable's unmute sets that same state to on. The controller reaches the session
 * through one field of its own, and the runnable reaches the controller through one field of its own.
 * Found once, and reachable from the runnable, or the patch stops.
 */
private fun BytecodePatchContext.findAudioState(run: Method, runCode: List<Instruction>): AudioState {
    val where = "${run.definingClass}->${run.name}"
    val toggle = reelsAudioToggle(::refuse)
    val controller = toggle.definingClass
    val code = toggle.code()
    val found = mutableListOf<AudioState>()
    for (at in code.indices) {
        val flip = soundFlipAt(code, at) ?: continue
        val factory = flip.factory
        val asks = flip.ask
        // The session register the static takes was loaded by the nearest write before it: an iget-object of the controller's.
        val sessionRegister = (code[at] as? FiveRegisterInstruction)?.registerC ?: continue
        val load = (at - 1 downTo 0).firstOrNull { (code[it] as? OneRegisterInstruction)?.registerA == sessionRegister } ?: continue
        val session = code[load].fieldReference() ?: continue
        if (code[load].opcode != Opcode.IGET_OBJECT || session.definingClass != controller || session.type != USER_SESSION) continue
        val controllerFields = runCode.mapNotNull { instruction ->
            instruction.fieldReference()?.takeIf { instruction.opcode == Opcode.IGET_OBJECT && it.definingClass == run.definingClass && it.type == controller }
        }.distinctBy { it.toString() }
        val player = findPlayerAudio(toggle, code, controller) ?: continue
        found += AudioState(controllerFields.singleOrNull() ?: continue, session, factory, asks, player)
    }
    val audio = found.distinctBy { "${it.sessionField}${it.state}${it.isOn}${it.player.flag}${it.player.playerFor}" }.singleOrNull()
        ?: refuse("$where: expected the audio toggle to read Reels sound state once, found ${found.size}")
    classDefBy(controller).fields.singleOrNull { it.name == audio.sessionField.name }
        ?: refuse("$where: ${audio.sessionField} isn't a field of $controller")
    val stateClass = classDefBy(audio.state.returnType)
    stateClass.methods.singleOrNull {
        it.name == audio.state.name && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("$where: ${audio.state} isn't a static of ${stateClass.type}")
    stateClass.methods.singleOrNull {
        it.name == audio.isOn.name && it.parameterTypes.isEmpty() && it.returnType == "Z" && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("$where: ${audio.isOn} isn't an instance method of ${stateClass.type}")
    // The runnable reaches all of it from its own class, so each piece must be public or share its package.
    if (!sessionReachable(run.definingClass, controller, audio)) refuse("$where can't reach the audio state from its own class")
    if (!playerReachable(run.definingClass, audio.player)) refuse("$where can't reach the player's audio state from its own class")
    return audio
}

/** Whether code in [from]'s class can use a member of [type] with [flags]: same package, or public in a public class. */
internal fun BytecodePatchContext.opensTo(from: String, type: String, flags: Int): Boolean =
    type.substringBeforeLast('/') == from.substringBeforeLast('/') ||
        (AccessFlags.PUBLIC.isSet(flags) && classDefByOrNull(type)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } == true)

/** Whether code in [from]'s class can read the session's sound state through [controller], the way [audio] says the toggle does. */
private fun BytecodePatchContext.sessionReachable(from: String, controller: String, audio: AudioState): Boolean {
    val sessionField = classDefByOrNull(controller)?.fields?.singleOrNull { it.name == audio.sessionField.name } ?: return false
    val stateClass = classDefByOrNull(audio.state.returnType) ?: return false
    val factory = stateClass.methods.singleOrNull {
        it.name == audio.state.name && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: return false
    val ask = stateClass.methods.singleOrNull {
        it.name == audio.isOn.name && it.parameterTypes.isEmpty() && it.returnType == "Z" && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: return false
    return opensTo(from, controller, AccessFlags.PUBLIC.value) && opensTo(from, controller, sessionField.accessFlags) &&
        opensTo(from, stateClass.type, factory.accessFlags) && opensTo(from, stateClass.type, ask.accessFlags)
}

/** Whether code in [from]'s class can walk [player] from the controller to the player's sound flag. */
private fun BytecodePatchContext.playerReachable(from: String, player: PlayerAudio): Boolean {
    fun reaches(method: MethodReference, interfaceCall: Boolean = false): Boolean {
        val owner = classDefByOrNull(method.definingClass) ?: return false
        val declared = owner.methods.singleOrNull {
            it.name == method.name && it.returnType == method.returnType &&
                it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
        } ?: return interfaceCall && AccessFlags.INTERFACE.isSet(owner.accessFlags) && opensTo(from, owner.type, AccessFlags.PUBLIC.value)
        return opensTo(from, owner.type, declared.accessFlags)
    }
    fun fieldOpen(field: FieldReference): Boolean {
        val declared = classDefByOrNull(field.definingClass)?.fields?.singleOrNull { it.name == field.name && it.type == field.type } ?: return false
        return opensTo(from, field.definingClass, declared.accessFlags)
    }
    return reaches(player.currentList) && player.indexOf?.let { reaches(it) } != false && reaches(player.holderAt, player.holderInterface) &&
        reaches(player.playerFor) && player.listCast?.let { classDefByOrNull(it) != null && opensTo(from, it, AccessFlags.PUBLIC.value) } != false &&
        player.resolve?.let { reaches(it) && player.resolverField?.let(::fieldOpen) == true } != false &&
        (player.stateOf?.let { reaches(it, player.stateOfInterface) } ?: pathOpen(from, player)) && fieldOpen(player.factoryField) && fieldOpen(player.flag)
}

/** Whether code in [from]'s class can walk 457's [PlayerAudio.statePath]: every class it casts to and every field it reads. */
private fun BytecodePatchContext.pathOpen(from: String, player: PlayerAudio): Boolean {
    val castFirst = player.statePath.firstOrNull()?.type != null || opensTo(from, player.playerType, AccessFlags.PUBLIC.value)
    return castFirst && player.statePath.isNotEmpty() && player.statePath.all { step ->
        step.type?.let { opensTo(from, it, AccessFlags.PUBLIC.value) } ?: step.field!!.let { field ->
            val declared = classDefByOrNull(field.definingClass)?.fields?.singleOrNull { it.name == field.name && it.type == field.type }
            declared != null && !AccessFlags.STATIC.isSet(declared.accessFlags) && opensTo(from, field.definingClass, declared.accessFlags)
        }
    }
}

/**
 * While the current reel has a player, the audio toggle reads the sound flag on the player's own state
 * object and flips that, then the session's. The player comes from the controller: its current list,
 * the position in it, the holder at that position (on 454 the list hands over its current holder
 * itself, see [holderChain]), then the controller's factory field turns that
 * holder into the player, whose state object holds the flag. Found as the one boolean read the toggle
 * flips ([flipsFlagAt]) whose object came from a no-argument call on that player, with the controller's
 * chain in front of it exactly as written above. On 458 the player is handed to the controller's
 * resolver first ([playerResolverAt]). Null when the toggle doesn't read it that way.
 */
private fun BytecodePatchContext.findPlayerAudio(toggle: Method, code: List<Instruction>, controller: String): PlayerAudio? {
    val found = mutableListOf<PlayerAudio>()
    val flow by lazy { ControlFlow.of(toggle.readOnly()) }
    for (x in 2 until code.size) {
        val read = code[x - 1]
        val flag = read.fieldReference()
        if (read.opcode != Opcode.IGET_BOOLEAN || flag == null || !flipsFlagAt(code, x - 1)) continue
        val holder = (read as TwoRegisterInstruction).registerB
        // The state object came from a no-argument call on the player, taken just before. 457's
        // player has no such call: the toggle casts it to its one implementation and reads the state.
        val taken = (x - 2 downTo maxOf(1, x - 30)).firstOrNull { code[it].opcode == Opcode.MOVE_RESULT_OBJECT && (code[it] as OneRegisterInstruction).registerA == holder }
        val stateCall = taken?.let { code[it - 1] }
        val stateOf = stateCall?.methodReference()?.takeIf { call ->
            (stateCall?.opcode == Opcode.INVOKE_INTERFACE || stateCall?.opcode == Opcode.INVOKE_VIRTUAL) &&
                call.parameterTypes.isEmpty() && call.returnType == flag.definingClass
        }
        val interfaceCall = stateOf != null && stateCall?.opcode == Opcode.INVOKE_INTERFACE
        val j: Int
        val playerType: String
        val statePath: List<PlayerStep>
        var resolver: PlayerResolver? = null
        if (stateOf != null) {
            val playerRegister = (stateCall as? FiveRegisterInstruction)?.registerC ?: continue
            // The player is what the controller's factory made of the holder, a few calls up.
            j = (taken!! - 2 downTo 6).firstOrNull { at ->
                code[at].opcode == Opcode.INVOKE_VIRTUAL && code[at].methodReference()?.returnType == stateOf.definingClass &&
                    (code[at + 1] as? OneRegisterInstruction)?.registerA == playerRegister && code[at + 1].opcode == Opcode.MOVE_RESULT_OBJECT
            } ?: continue
            playerType = stateOf.definingClass
            statePath = emptyList()
        } else {
            // The player is the answer of the factory call right in front of the path's start, or
            // on 458 of the resolver's, which took the factory's.
            val path = valuePath(code, x - 1, holder) ?: continue
            if (path.steps.lastOrNull()?.field?.type != flag.definingClass || code[path.start].opcode != Opcode.MOVE_RESULT_OBJECT) continue
            val answered = path.start - 1
            if (answered < 6 || code[answered].opcode != Opcode.INVOKE_VIRTUAL || code[answered].methodReference()?.returnType != path.player) continue
            resolver = playerResolverAt(flow, code, answered, controller, path.player)
            j = resolver?.madeAt ?: answered
            if (j < 6) continue
            playerType = path.player
            statePath = path.steps
        }
        val playerFor = code[j].methodReference() ?: continue
        val make = code[j] as? FiveRegisterInstruction ?: continue
        if (make.registerCount != 2 || playerFor.parameterTypes.size != 1) continue
        val factoryLoad = code[j - 1]
        val factoryField = factoryLoad.fieldReference()
        if (factoryLoad.opcode != Opcode.IGET_OBJECT || factoryField == null || factoryField.definingClass != controller ||
            factoryField.type != playerFor.definingClass || (factoryLoad as OneRegisterInstruction).registerA != make.registerC
        ) continue
        if (code[j - 2].opcode != Opcode.IF_EQZ || code[j - 3].opcode != Opcode.MOVE_RESULT_OBJECT) continue
        if (make.registerD != (code[j - 3] as OneRegisterInstruction).registerA) continue
        val chain = holderChain(code, j - 4, controller) ?: continue
        if (playerFor.parameterTypes[0] != chain.holderAt.returnType) continue
        found += PlayerAudio(
            chain.list, chain.indexOf, chain.holderAt, chain.holderInterface, chain.listCast, factoryField, playerFor, stateOf, interfaceCall,
            playerType, statePath, flag, resolver?.field, resolver?.resolve,
        )
    }
    return found.distinctBy {
        "${it.currentList}${it.listCast}${it.holderAt}${it.playerFor}${it.resolverField}${it.resolve}${it.stateOf}${it.statePath.joinToString()}${it.flag}"
    }.singleOrNull()
}

/**
 * Whether the toggle flips the boolean it reads at [at]. Up to 457 an xor with 1 comes right after
 * the read. 458 branches instead, as it does for the session's ([soundFlipAt]): a yes jumps past a
 * `const 1`, and that constant's register is written back to the same field of the same object
 * further down (084h.A1X reads and writes 04PO.A00 on 386421780).
 */
private fun flipsFlagAt(code: List<Instruction>, at: Int): Boolean {
    val read = code[at] as TwoRegisterInstruction
    val next = code.getOrNull(at + 1) ?: return false
    if (next.opcode == Opcode.XOR_INT_LIT8) {
        return (next as NarrowLiteralInstruction).narrowLiteral == 1 && (next as TwoRegisterInstruction).registerB == read.registerA
    }
    val one = code.getOrNull(at + 2) ?: return false
    if (next.opcode != Opcode.IF_NEZ || (next as OneRegisterInstruction).registerA != read.registerA ||
        one.opcode != Opcode.CONST_4 || (one as NarrowLiteralInstruction).narrowLiteral != 1
    ) return false
    // The yes lands right past the 1.
    val units = code.take(at + 3).sumOf { it.codeUnits }
    val branchAt = code.take(at + 1).sumOf { it.codeUnits }
    if (branchAt + (next as OffsetInstruction).codeOffset != units) return false
    val flipped = (one as OneRegisterInstruction).registerA
    val flag = code[at].fieldReference()
    return (at + 3..code.lastIndex).any { index ->
        code[index].opcode == Opcode.IPUT_BOOLEAN && code[index].fieldReference() == flag &&
            (code[index] as TwoRegisterInstruction).let { it.registerA == flipped && it.registerB == read.registerB }
    }
}

/** 458's player resolver: the controller's [field] holding it, its [resolve] call, and [madeAt], the factory's call whose player it takes. */
private class PlayerResolver(val field: FieldReference, val resolve: MethodReference, val madeAt: Int)

/** How far back from the resolver's call the factory's may be, counted in instructions run. */
private const val RESOLVER_REACH = 8

/**
 * 458's toggle doesn't read the state off the player the factory made. It hands that player to a
 * resolver the controller keeps in a field of its own, a virtual call taking a player and answering
 * one (084m.A03 on 386421780, which answers a paired reel's player in the player's place), and reads
 * the state off the answer. The call at [at] is that one when the instruction before it loads its
 * receiver from a field of [controller], and the player it takes is the answer of a call reached by
 * walking back from that load one way only: each step has a single way in, and none of them writes
 * the player's register but the call's own answer. Null when [at] isn't such a call, which is every
 * build up to 457, where the call at [at] is the factory's.
 */
private fun playerResolverAt(flow: ControlFlow, code: List<Instruction>, at: Int, controller: String, player: String): PlayerResolver? {
    val resolve = code[at].methodReference() ?: return null
    val call = code[at] as? FiveRegisterInstruction ?: return null
    if (resolve.returnType != player || resolve.parameterTypes.map(Any::toString) != listOf(player) || call.registerCount != 2) return null
    val load = code.getOrNull(at - 1) ?: return null
    val field = load.fieldReference()
    if (load.opcode != Opcode.IGET_OBJECT || field == null || field.definingClass != controller || field.type != resolve.definingClass ||
        (load as OneRegisterInstruction).registerA != call.registerC
    ) return null
    val taken = call.registerD
    var here = at - 1
    repeat(RESOLVER_REACH) {
        val before = code.indices.filter { here in flow.normal[it] || here in flow.exceptional[it] }
        here = before.singleOrNull() ?: return null
        val step = code[here]
        if (step.opcode.setsRegister() && (step as? OneRegisterInstruction)?.registerA == taken) {
            val made = code.getOrNull(here - 1)?.methodReference()
            return if (step.opcode == Opcode.MOVE_RESULT_OBJECT && made != null && made.returnType == player) {
                PlayerResolver(field, resolve, here - 1)
            } else {
                null
            }
        }
    }
    return null
}

private class HolderChain(
    val list: MethodReference,
    val indexOf: MethodReference?,
    val holderAt: MethodReference,
    val holderInterface: Boolean,
    val listCast: String? = null,
)

/**
 * The holder the factory takes, asked at [at], and the controller's list it came from. Through 453 the
 * list's position and the holder there (`indexOf()I` then `holderAt(I)`, virtual calls on one class); on
 * 454 the list is an interface whose no-argument call hands over the current holder. Either way the list
 * is a no-argument virtual call on the controller, answering the holder call's class. Other 454 builds keep
 * the position and the holder there but answer the list as an interface and check-cast it to the class
 * asking them; the cast is kept so the hook can repeat it.
 */
private fun holderChain(code: List<Instruction>, at: Int, controller: String): HolderChain? {
    val ask = code.getOrNull(at) as? FiveRegisterInstruction ?: return null
    val holderAt = code[at].methodReference() ?: return null
    val holderInterface = code[at].opcode == Opcode.INVOKE_INTERFACE
    if (!holderInterface && code[at].opcode != Opcode.INVOKE_VIRTUAL) return null
    fun listAt(call: Int, cast: Boolean = false): MethodReference? {
        val list = code.getOrNull(call)?.methodReference() ?: return null
        if (code[call].opcode != Opcode.INVOKE_VIRTUAL || code.getOrNull(call + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) return null
        return list.takeIf { it.definingClass == controller && it.parameterTypes.isEmpty() && (cast || it.returnType == holderAt.definingClass) }
    }
    if (holderAt.parameterTypes.isEmpty()) {
        val listTaken = code.getOrNull(at - 1) as? OneRegisterInstruction ?: return null
        if (ask.registerCount != 1 || code[at - 1].opcode != Opcode.MOVE_RESULT_OBJECT || ask.registerC != listTaken.registerA) return null
        return listAt(at - 2)?.let { HolderChain(it, null, holderAt, holderInterface) }
    }
    val index = code.getOrNull(at - 1) as? OneRegisterInstruction ?: return null
    val indexOf = code.getOrNull(at - 2)?.methodReference() ?: return null
    if (holderInterface || holderAt.parameterTypes.map(Any::toString) != listOf("I") || code[at - 1].opcode != Opcode.MOVE_RESULT ||
        ask.registerCount != 2 || ask.registerD != index.registerA || code[at - 2].opcode != Opcode.INVOKE_VIRTUAL ||
        indexOf.parameterTypes.isNotEmpty() || indexOf.returnType != "I" || indexOf.definingClass != holderAt.definingClass
    ) return null
    val cast = code.getOrNull(at - 3)?.takeIf { it.opcode == Opcode.CHECK_CAST }
    if (cast == null) return listAt(at - 4)?.let { HolderChain(it, indexOf, holderAt, false) }
    val castTo = (cast as ReferenceInstruction).reference.toString()
    val castRegister = (cast as OneRegisterInstruction).registerA
    val taken = code.getOrNull(at - 4) as? OneRegisterInstruction ?: return null
    if (castTo != holderAt.definingClass || castRegister != ask.registerC || code[at - 4].opcode != Opcode.MOVE_RESULT_OBJECT ||
        taken.registerA != castRegister || (code[at - 2] as? FiveRegisterInstruction)?.registerC != castRegister
    ) return null
    return listAt(at - 5, cast = true)?.let { HolderChain(it, indexOf, holderAt, false, castTo) }
}

/**
 * Past the volume runnable's adjustment: ask [KEEP_MUTED] with the direction it used and whether Reels
 * sound is on (1, 0, or -1 where the controller or session isn't there to ask), and on a yes return
 * before the unmute. A reel whose sound is already on keeps the unmute, so a fade-in still finishes.
 */
internal fun BytecodePatchContext.applyKeepMuted(site: VolumeSite) {
    val (direction, state, self) = site.scratch
    val audio = site.audio
    val player = audio.player
    val holder = player.indexOf?.let { indexOf ->
        """
            ${player.listCast?.let { "check-cast v$direction, $it" } ?: ""}
            invoke-virtual { v$direction }, $indexOf
            move-result v$state
            invoke-virtual { v$direction, v$state }, ${player.holderAt}
        """
    } ?: "${if (player.holderInterface) "invoke-interface" else "invoke-virtual"} { v$direction }, ${player.holderAt}"
    mutable(site.run).apply {
        addInstructionsWithLabels(
            site.index,
            """
                move-object/from16 v$self, p0
                iget-object v$state, v$self, ${audio.controllerField}
                if-eqz v$state, :unknown
                invoke-virtual { v$state }, ${player.currentList}
                move-result-object v$direction
                if-eqz v$direction, :session
                $holder
                move-result-object v$direction
                if-eqz v$direction, :session
                iget-object v$state, v$self, ${audio.controllerField}
                iget-object v$state, v$state, ${player.factoryField}
                if-eqz v$state, :session
                invoke-virtual { v$state, v$direction }, ${player.playerFor}
                move-result-object v$direction
                if-eqz v$direction, :session
                ${player.resolve?.let { "iget-object v$state, v$self, ${audio.controllerField}" } ?: ""}
                ${player.toResolved("v$direction", "v$state", "v$state", ":session")}
                ${player.toState("v$direction", ":session")}
                iget-boolean v$state, v$direction, ${player.flag}
                goto :ask
                :session
                iget-object v$state, v$self, ${audio.controllerField}
                if-eqz v$state, :unknown
                iget-object v$state, v$state, ${audio.sessionField}
                if-eqz v$state, :unknown
                invoke-static { v$state }, ${audio.state}
                move-result-object v$state
                invoke-virtual { v$state }, ${audio.isOn}
                move-result v$state
                goto :ask
                :unknown
                const/4 v$state, -1
                :ask
                iget v$direction, v$self, ${site.direction}
                invoke-static { v$direction, v$state }, $KEEP_MUTED
                move-result v$direction
                if-eqz v$direction, :stock
                return-void
            """,
            ExternalLabel("stock", getInstruction(site.index)),
        )
    }
}

/**
 * What the speaker icon beside a reel (#608) needs: the controller's maybeResumePlayer, its audio
 * toggle, and the sound state the toggle reads, with whether the extension can read it the player's
 * way ([playerOpen]) and the session's ([sessionOpen]). [controllerParameter] is the register
 * maybeResumePlayer gets its controller in: `this`, or on 457, where it's static, its controller parameter.
 */
internal class SpeakerSite(
    val resume: Method,
    val controllerParameter: String,
    val toggle: Method,
    val controller: String,
    val audio: AudioState,
    val playerOpen: Boolean,
    val sessionOpen: Boolean,
)

/**
 * The controller starts each reel through maybeResumePlayer ([reelsResumePlayers]), an instance
 * method of its own, so a hook first thing there hands the extension the controller of the reel on
 * screen. The icon's tap calls the controller's audio toggle from the extension, so the controller
 * must be public (the toggle already is), and the icon reads the sound state the way the volume key's
 * hook does, through whichever of its two routes the extension can reach. Null with a note when any
 * of it isn't so: the tap and the volume keys still go in.
 */
internal fun BytecodePatchContext.findSpeakerSite(tap: ReelTapSite, volume: VolumeSite): SpeakerSite? {
    fun leftOut(why: String): SpeakerSite? {
        patchLog.info("$PATCH: $why. The speaker icon beside a reel does nothing in this build.")
        return null
    }
    val controller = tap.controller
    val resumes = reelsResumePlayers()
    val resume = resumes.singleOrNull() ?: return leftOut("expected one method loading \"$RESUME_PLAYER_TRACE\", found ${resumes.size}")
    val where = "${resume.definingClass}->${resume.name}"
    if (resume.definingClass != controller) return leftOut("$where isn't in $controller")
    if (resume.implementation == null) return leftOut("$where has no body")
    // 457 made maybeResumePlayer static, the controller one of its parameters.
    val controllerParameter = if (!AccessFlags.STATIC.isSet(resume.accessFlags)) "p0" else {
        val taking = resume.parameterTypes.indices.filter { resume.parameterTypes[it].toString() == controller }
        resume.parameterRegister(taking.singleOrNull() ?: return leftOut("$where is static and takes ${taking.size} $controller parameters, not one"))
    }
    if (0 in resume.jumpTargets()) return leftOut("something in $where jumps to its start")
    if (0 in tap.toggle.jumpTargets()) return leftOut("something in $controller->${tap.toggle.name} jumps to its start")
    if (!AccessFlags.PUBLIC.isSet(classDefBy(controller).accessFlags)) return leftOut("$controller isn't public, so the extension can't call its audio toggle")
    val stubs = classDefByOrNull(REEL_TAP_AND_VOLUME)?.methods?.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(OBJECT) &&
            (it.name == TOGGLE_AUDIO_STUB && it.returnType == "V" || it.name == AUDIO_ON_STUB && it.returnType == "I")
    } ?: emptyList()
    if (stubs.size != 2) return leftOut("$REEL_TAP_AND_VOLUME doesn't have its $TOGGLE_AUDIO_STUB and $AUDIO_ON_STUB stubs")
    val audio = volume.audio
    val playerOpen = playerReachable(REEL_TAP_AND_VOLUME, audio.player)
    val sessionOpen = sessionReachable(REEL_TAP_AND_VOLUME, controller, audio)
    if (!playerOpen && !sessionOpen) patchLog.info("$PATCH: the extension can't read the Reels sound state, so the speaker icon always shows sound on.")
    return SpeakerSite(resume, controllerParameter, tap.toggle, controller, audio, playerOpen, sessionOpen)
}

/**
 * Hands the extension the controller first thing in maybeResumePlayer (through the range form, which
 * names `this` or the controller parameter wherever it sits), asks the icon to redraw first thing in the audio toggle, so a mute
 * from Instagram's own button or a tap shows on the icon too, and fills the extension's two stubs: the
 * toggle's call with the reason the audio button gives, and the sound state, read the player's way
 * first and the session's way when the reel has no player yet, -1 when neither can be read.
 */
internal fun BytecodePatchContext.applySpeaker(site: SpeakerSite) {
    mutable(site.resume).addInstructions(0, "invoke-static/range { ${site.controllerParameter} .. ${site.controllerParameter} }, $SPEAKER_RESUMING")
    mutable(site.toggle).addInstructions(0, "invoke-static { }, $SPEAKER_REFRESH")

    val bridges = mutableClassDefBy(REEL_TAP_AND_VOLUME)
    fun stub(name: String) = bridges.methods.single {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(OBJECT)
    }
    val call = when (site.toggle.parameterTypes.map(Any::toString)) {
        listOf("I") -> "invoke-virtual { p0, v0 }, ${site.controller}->${site.toggle.name}(I)V"
        else -> """
            const/4 v1, 0x1
            invoke-virtual { p0, v0, v1 }, ${site.controller}->${site.toggle.name}(IZ)V
        """.trimIndent()
    }
    rewriteStub(
        bridges, stub(TOGGLE_AUDIO_STUB), 2,
        """
            check-cast p0, ${site.controller}
            const/4 v0, $BUTTON_REASON
            $call
            return-void
        """,
    )

    val audio = site.audio
    val player = audio.player
    val holder = player.indexOf?.let { indexOf ->
        """
            ${player.listCast?.let { "check-cast v0, $it" } ?: ""}
            invoke-virtual { v0 }, $indexOf
            move-result v1
            invoke-virtual { v0, v1 }, ${player.holderAt}
        """
    } ?: "${if (player.holderInterface) "invoke-interface" else "invoke-virtual"} { v0 }, ${player.holderAt}"
    val byPlayer = if (!site.playerOpen) "" else """
        invoke-virtual { p0 }, ${player.currentList}
        move-result-object v0
        if-eqz v0, :session
        $holder
        move-result-object v0
        if-eqz v0, :session
        iget-object v1, p0, ${player.factoryField}
        if-eqz v1, :session
        invoke-virtual { v1, v0 }, ${player.playerFor}
        move-result-object v0
        if-eqz v0, :session
        ${player.toResolved("v0", "v1", "p0", ":session")}
        ${player.toState("v0", ":session")}
        iget-boolean v1, v0, ${player.flag}
        return v1
    """
    val bySession = if (!site.sessionOpen) "" else """
        iget-object v1, p0, ${audio.sessionField}
        if-eqz v1, :unknown
        invoke-static { v1 }, ${audio.state}
        move-result-object v1
        if-eqz v1, :unknown
        invoke-virtual { v1 }, ${audio.isOn}
        move-result v1
        return v1
    """
    rewriteStub(
        bridges, stub(AUDIO_ON_STUB), 2,
        """
            check-cast p0, ${site.controller}
            $byPlayer
            :session
            $bySession
            :unknown
            const/4 v1, -1
            return v1
        """,
    )
}

/**
 * IgFragmentActivity's own dispatchTouchEvent, which every touch on the Reels viewer passes through
 * first. Null with a note when the build has no such method or something jumps to its start: the
 * rest still goes in, and with Keep playing a tap on the play icon keeps the reel playing like any
 * other tap.
 */
internal fun BytecodePatchContext.findPlayIconTouch(): Method? {
    fun leftOut(why: String): Method? {
        patchLog.info("$PATCH: $why. With Keep playing, a tap on the play icon over a reel doesn't pause it in this build.")
        return null
    }
    val activity = classDefByOrNull(FRAGMENT_ACTIVITY) ?: return leftOut("this build has no $FRAGMENT_ACTIVITY")
    val touches = activity.methods.filter {
        it.name == "dispatchTouchEvent" && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(MOTION_EVENT) &&
            it.implementation != null
    }
    val touch = touches.singleOrNull()
        ?: return leftOut("expected $FRAGMENT_ACTIVITY to have one dispatchTouchEvent of its own, found ${touches.size}")
    if (0 in touch.jumpTargets()) return leftOut("something in $FRAGMENT_ACTIVITY->dispatchTouchEvent jumps to its start")
    return touch
}

/**
 * The touch hook goes first in dispatchTouchEvent, or right after Tap to play's TapClock when that's
 * already there, since TapClock has to stay first. It never answers, so the code after it sees every
 * touch as before, and the range form names the activity and the event wherever they sit.
 */
internal fun BytecodePatchContext.applyPlayIconTouch(touch: Method) {
    val method = mutable(touch)
    val first = method.code().firstOrNull()?.methodReference()
    val afterTapClock = first != null &&
        "${first.definingClass}->${first.name}(${first.parameterTypes.joinToString("")})${first.returnType}" == TAP_CLOCK
    method.addInstructions(if (afterTapClock) 1 else 0, "invoke-static/range { p0 .. p1 }, $PLAY_ICON_TOUCH")
}

private const val AUDIO_MANAGER = "Landroid/media/AudioManager;"

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

/** The index the branch at [index] lands on, or -1. */
private fun List<Instruction>.target(index: Int): Int {
    val address = IntArray(size + 1)
    forEachIndexed { i, instruction -> address[i + 1] = address[i] + instruction.codeUnits }
    return address.indexOf(address[index] + (this[index] as OffsetInstruction).codeOffset)
}
