/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.taptoplay

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

internal const val PATCH = "Tap to play"

internal const val TAP_TO_PLAY = "$EXTENSION_PACKAGE/media/TapToPlay;"
internal const val ALLOW_START = "$TAP_TO_PLAY->allowStart(Ljava/lang/Object;Ljava/lang/String;I)Z"
internal const val ALLOW_DIRECT_START = "$TAP_TO_PLAY->allowDirectStart(Ljava/lang/Object;Ljava/lang/String;)Z"
internal const val PAUSED = "$TAP_TO_PLAY->paused(Ljava/lang/Object;Ljava/lang/String;)V"
internal const val REBOUND = "$TAP_TO_PLAY->rebound(Ljava/lang/Object;)V"
internal const val AUTOPLAY_ALLOWED = "$TAP_TO_PLAY->autoplayAllowed(I)Z"
internal const val PLAY_BUTTON_TAPPED = "$TAP_TO_PLAY->playButtonTapped(Ljava/lang/Object;)V"

/** The copy of an outlined play button click that takes the click event too ([OutlinedClick]). */
internal const val PLAY_BUTTON_CLICK = "hushgramPlayButtonClick"
internal const val TOUCH = "$EXTENSION_PACKAGE/media/TapClock;->touch(Landroid/app/Activity;Landroid/view/MotionEvent;)V"

/** The strings Instagram's build keeps in its players' own log lines, which pick each method out. */
internal const val PLAY_INTERNAL = "IgVideoPlayerImpl.playInternal playAfterSeek: "
internal const val GROOT_PREPARE = "IgGrootPlayer.prepare"
internal val GROOT_PLAY = listOf("retry", "play_after_recovery")
// 459 dropped the check's "zero_rating_or_data_saver" reason; the egress cap's stayed in every build.
internal val AUTOPLAY_CHECKER = listOf("VideoAutoplayChecker", "egress_capping_enabled")
internal const val PLAY_BUTTON_BINDER = "VideoPlayButtonBinder.bindView"

/** The activity every Instagram screen extends, which Redex leaves under its own name. */
internal const val FRAGMENT_ACTIVITY = "Lcom/instagram/base/activity/IgFragmentActivity;"

/** The Reels viewer's config, which Redex leaves under its own name, and its video logger is made with. */
internal const val CLIPS_VIEWER_CONFIG = "Lcom/instagram/clips/intf/ClipsViewerConfig;"
private const val MOTION_EVENT = "Landroid/view/MotionEvent;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val ENUM = "Ljava/lang/Enum;"
private const val CONTEXT = "Landroid/content/Context;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val FUNCTION0_RUN = "$FUNCTION0->invoke()$OBJECT"

/**
 * Videos, reels and stories wait for a tap.
 *
 * Instagram 449 plays through IgGrootPlayer. A feed video or a reel starts through
 * IgVideoPlayerImpl's playInternal, which plays the IgGrootPlayer it holds; the story viewer and a
 * few other screens play an IgGrootPlayer themselves. Both starts ask the extension first, handing
 * it that IgGrootPlayer, and a start no tap asked for returns before it does anything. playInternal
 * is gated before it marks the video as playing, so a later tap finds it stopped and starts it.
 * IgGrootPlayer's pause and prepare tell the extension when what a tap started has ended, every
 * touch on an Instagram screen goes past the tap clock, and Instagram's own autoplay check answers
 * no, so the feed draws its play button. That button is a Litho one that stays drawn until the post
 * is, so its click tells the extension, which hides it while the video it started plays. A tap on a
 * reel resumes it only when Instagram knows you paused it, so the Reels tap's decision goes past the
 * extension too, which sends a tap on a reel that isn't playing down the resume path ([hookReelTap]).
 * The story player resumes on the release of a press and hold only a story that played before the
 * press, so the flag its resume checks goes past the extension as well ([hookStoryRelease]). When
 * Instagram's own auto scroll in Reels moves on to the next reel, the move tells the extension just
 * before the pager moves, and the extension counts it as a tap on the reel it moves to, so auto scroll
 * carries on reel after reel instead of stopping at the first reel the gate held ([hookAutoScroll]).
 * A feed carousel swiped to a video page stopped the page before only through the new page's start,
 * so its page listener tells the extension of the change after the autoplay check, and the extension
 * stops a video page before the way Instagram does for a photo page ([hookCarouselPage]).
 * playInternal also tells the extension whether its player is the Reels viewer's ([findReelsLogger]),
 * so the extension's choice of where Tap to play holds starts can leave Reels out, or everything else.
 *
 * Everything is found before anything changes, so a build that differs stops the patch naming
 * what it couldn't find, and nothing is half done. The exceptions are a build where nothing
 * loads the auto scroller's event and one where no page listener loads the carousel's swipe count
 * and asks the autoplay check, which get every other hook and a note in the patch log
 * ([findAutoScroll] and [findCarouselPage] say why).
 */
@Suppress("unused")
val tapToPlayPatch = bytecodePatch(
    name = "Tap to play",
    description = "Makes videos, reels and stories wait for your tap instead of starting by themselves, like " +
        "Instagram does when it saves mobile data. A choice under the switch picks where: Reels, Explore, both, " +
        "or everything but them. Starts off. Turn it on in HushGram settings > Playback.",
) {
    category("Playback")
    dependsOn(settingsPatch)
    compatibleWith(*AppCompatibilities.instagram())
    dependsOn(instagramExtensionPatch)

    execute {
        requireStatusMethod("tapToPlay")
        holdStartsWithoutATap()
        enableStatus("tapToPlay")
    }
}

/** Every method this patch changes, found and checked before any of them is. */
internal class PlayerHooks(
    val playInternal: Method,
    val grootField: FieldReference,
    val reelsLogger: ReelsLogger,
    val play: Method,
    val pause: Method,
    val prepare: Method,
    val checker: Method,
    val touch: Method,
    val playButton: PlayButtonClick,
)

/**
 * The feed's Litho play button's click, the index of its call that hands the video to Instagram,
 * and which of its parameters is the click event. [runs] when the click runs its start itself (459
 * on), where the hook goes in front of that run, not after it. [outlined] when the click is a static
 * that never gets the event, which then goes to a copy taking it last.
 */
internal class PlayButtonClick(
    val method: Method,
    val call: Int,
    val event: Int,
    val runs: Boolean = false,
    val outlined: OutlinedClick? = null,
) {
    /** Where the hook goes: right after the call handing the start over, or right before the start's own run. */
    val hookAt: Int get() = if (runs) call else call + 1
}

/** The lambda's invoke(Object), which gets the click event, and where it calls the click outlined from it. */
internal class OutlinedClick(val caller: Method, val at: Int)

internal fun BytecodePatchContext.holdStartsWithoutATap() {
    val hooks = findPlayerHooks()
    val reelTap = findReelTap()
    val storyRelease = findStoryRelease(hooks.prepare.definingClass)
    val autoScroll = findAutoScroll()
    val carouselPage = findCarouselPage(hooks.checker)

    mutable(hooks.playInternal).apply {
        requireLocals(PATCH, 2)
        val reason = parameterRegister(startReasonIndex())
        addInstructionsWithLabels(
            0,
            """
                iget-object v0, p0, ${hooks.grootField}
                iget-object v1, p0, ${hooks.reelsLogger.field}
                instance-of v1, v1, ${hooks.reelsLogger.type}
                invoke-static { v0, $reason, v1 }, $ALLOW_START
                move-result v0
                if-nez v0, :start
                return-void
            """,
            ExternalLabel("start", getInstruction(0)),
        )
    }
    mutable(hooks.play).apply {
        requireLocals(PATCH, 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. p1 }, $ALLOW_DIRECT_START
                move-result v0
                if-nez v0, :start
                return-void
            """,
            ExternalLabel("start", getInstruction(0)),
        )
    }
    mutable(hooks.pause).addInstructions(0, "invoke-static/range { p0 .. p1 }, $PAUSED")
    mutable(hooks.prepare).addInstructions(0, "invoke-static/range { p0 .. p0 }, $REBOUND")
    mutable(hooks.checker).apply {
        // The call goes in at each return's own label, so a branch straight to a return passes
        // through it too. The hook takes the answer as an int: ART lets a boolean method return a
        // register it types as int or byte (an and-int/lit8 before the return is enough), and a
        // boolean parameter would fail verification on that when the class loads.
        implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN }
            .map { it.index to (it.value as OneRegisterInstruction).registerA }
            .asReversed()
            .forEach { (index, register) ->
                addInstructionsAtControlFlowLabel(
                    index,
                    """
                        invoke-static/range { v$register .. v$register }, $AUTOPLAY_ALLOWED
                        move-result v$register
                    """,
                )
            }
    }
    mutable(hooks.touch).addInstructions(0, "invoke-static/range { p0 .. p1 }, $TOUCH")
    // After the call, so a branch to the instruction after it, from the click's other cases, skips
    // the hook. Where the click runs its start itself, in front of that run instead: 459 jumps onto
    // the run from another case's lambda, and the jump keeps its label on the run, past the hook.
    val click = hooks.playButton.outlined?.let { takingTheEvent(hooks.playButton.method, it) } ?: mutable(hooks.playButton.method)
    click.addInstructions(
        hooks.playButton.hookAt,
        click.parameterRegister(hooks.playButton.event).let { "invoke-static/range { $it .. $it }, $PLAY_BUTTON_TAPPED" },
    )
    hookReelTap(reelTap)
    hookStoryRelease(storyRelease)
    autoScroll?.let { hookAutoScroll(it) }
    carouselPage?.let { hookCarouselPage(it) }
}

/**
 * The players' play, pause and prepare, the autoplay check and the touch dispatch, each the one
 * method of its shape holding its strings. playInternal must read the IgGrootPlayer it plays from
 * a field of its own player, so the hook can hand that player over first thing; the play and
 * prepare must be IgGrootPlayer's, the class holding [GROOT_PREPARE].
 */
internal fun BytecodePatchContext.findPlayerHooks(): PlayerHooks {
    val preparers = mutableListOf<Method>()
    val checkers = mutableListOf<Method>()
    classesHolding(GROOT_PREPARE).forEach { classDef -> classDef.methods.filterTo(preparers) { GROOT_PREPARE in it.strings() } }
    classesHolding(*AUTOPLAY_CHECKER.toTypedArray()).forEach { classDef ->
        classDef.methods.filterTo(checkers) { it.strings().containsAll(AUTOPLAY_CHECKER) }
    }
    val playInternal = findPlayInternal()
    val owner = playInternal.definingClass
    if (playInternal.parameterRegisterNumber(playInternal.startReasonIndex()) > 15) {
        throw PatchException("$PATCH: $owner->${playInternal.name} keeps its start reason past v15")
    }

    val prepare = preparers.singleOrNull()
        ?: throw PatchException("$PATCH: expected one method holding \"$GROOT_PREPARE\", found ${preparers.size}")
    val groot = classDefBy(prepare.definingClass)
    if (AccessFlags.STATIC.isSet(prepare.accessFlags) || prepare.returnType != "V") {
        throw PatchException("$PATCH: ${groot.type}->${prepare.name}, IgGrootPlayer's prepare, isn't an instance method returning nothing")
    }

    val plays = groot.instanceMethods { it.parameterTypes.map(Any::toString) == listOf(STRING, "Z") && it.strings().containsAll(GROOT_PLAY) }
    val play = plays.singleOrNull()
        ?: throw PatchException("$PATCH: expected one play (String, boolean) in ${groot.type} holding $GROOT_PLAY, found ${plays.size}")

    // IgGrootPlayer's pause takes the reason and hands that same parameter on to the player
    // underneath, a (String) method of another class. Its other (String) method holds log lines and
    // hands its parameter to a (String, String) one. On 451's 385713073 the pause also notes first
    // whether the reason is a tap's ("tapped", "single_tap_paused"), so it holds strings of its own.
    val pauses = groot.instanceMethods { method ->
        method.parameterTypes.map(Any::toString) == listOf(STRING) &&
            method.code().any { instruction ->
                val call = instruction.methodReference()
                instruction.opcode == Opcode.INVOKE_VIRTUAL && call != null && call.definingClass != groot.type &&
                    call.returnType == "V" && call.parameterTypes.map(Any::toString) == listOf(STRING) &&
                    (instruction as FiveRegisterInstruction).registerD == method.parameterRegisterNumber(0)
            }
    }
    val pause = pauses.singleOrNull()
        ?: throw PatchException("$PATCH: expected one pause (String) in ${groot.type} handing its reason on, found ${pauses.size}")

    val grootField = playInternal.grootField(groot.type, play)

    val checker = checkers.singleOrNull()
        ?: throw PatchException("$PATCH: expected one method holding $AUTOPLAY_CHECKER, found ${checkers.size}")
    if (AccessFlags.STATIC.isSet(checker.accessFlags) || checker.returnType != "Z" || checker.parameterTypes.isNotEmpty()) {
        throw PatchException("$PATCH: ${checker.definingClass}->${checker.name}, the autoplay check, isn't an instance method answering a boolean")
    }
    if (checker.code().none { it.opcode == Opcode.RETURN }) {
        throw PatchException("$PATCH: ${checker.definingClass}->${checker.name}, the autoplay check, never returns")
    }

    val activity = classDefByOrNull(FRAGMENT_ACTIVITY)
        ?: throw PatchException("$PATCH: this build has no $FRAGMENT_ACTIVITY")
    val touch = activity.methods.singleOrNull {
        it.name == "dispatchTouchEvent" && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(MOTION_EVENT) &&
            it.implementation != null
    } ?: throw PatchException("$PATCH: $FRAGMENT_ACTIVITY has no dispatchTouchEvent of its own")

    return PlayerHooks(playInternal, grootField, findReelsLogger(owner), play, pause, prepare, checker, touch, findPlayButtonClick())
}

/**
 * IgVideoPlayerImpl's playInternal, the one method holding [PLAY_INTERNAL]. Up to 458 Redex made it
 * static void (its player, String, boolean, boolean); 459 keeps it an instance method of the player,
 * void (boolean, String, boolean, boolean), the play-after-seek flag first and a flag of its own
 * added last (`LX/05k3;->A0M` on 386513489). Either way p0 is the player and the one String is the
 * start reason ([startReasonIndex]). Its class is the player every feed, reel and story video plays
 * through, so a patch that needs that class asks here and fails under its own name, [patch], when
 * the build differs.
 */
internal fun BytecodePatchContext.findPlayInternal(patch: String = PATCH): Method {
    val internals = mutableListOf<Method>()
    classesHolding(PLAY_INTERNAL).forEach { classDef -> classDef.methods.filterTo(internals) { PLAY_INTERNAL in it.strings() } }
    val playInternal = internals.singleOrNull()
        ?: throw PatchException("$patch: expected one method holding \"$PLAY_INTERNAL\", found ${internals.size}")
    val owner = playInternal.definingClass
    val parameters = playInternal.parameterTypes.map(Any::toString)
    val static = AccessFlags.STATIC.isSet(playInternal.accessFlags)
    val shaped = playInternal.returnType == "V" &&
        if (static) parameters == listOf(owner, STRING, "Z", "Z") else parameters == listOf("Z", STRING, "Z", "Z")
    if (!shaped) {
        throw PatchException(
            "$patch: $owner->${playInternal.name}, playInternal, isn't static void ($owner, String, boolean, boolean) " +
                "or an instance void (boolean, String, boolean, boolean)",
        )
    }
    return playInternal
}

/** The index of playInternal's start reason among its declared parameters, its one String. */
internal fun Method.startReasonIndex(): Int = parameterTypes.map(Any::toString).indexOf(STRING)

/** [player]'s field holding the video logger it was made with, and the class of the Reels viewer's logger. */
internal class ReelsLogger(val field: FieldReference, val type: String)

/**
 * The video logger the Reels viewer makes its players with. IgVideoPlayerImpl, [player], keeps the
 * logger it was made with in a final field, and the Reels viewer's logger is the one subclass of
 * that field's type whose constructor takes a [CLIPS_VIEWER_CONFIG] first and keeps it. A player
 * whose logger is one of those, or of a subclass, plays in the Reels viewer, which playInternal's
 * hook checks with an instance-of. A reel in the feed is the feed's player, with the feed's logger.
 */
internal fun BytecodePatchContext.findReelsLogger(player: String): ReelsLogger {
    val fields = classDefBy(player).fields
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.FINAL.isSet(it.accessFlags) && it.type.startsWith("L") }
        .groupBy { it.type }
    val loggers = Fingerprint(
        name = "<init>",
        filters = listOf(fieldAccess(type = CLIPS_VIEWER_CONFIG, opcode = Opcode.IPUT_OBJECT)),
        custom = { method, classDef -> method.parameterTypes.firstOrNull()?.toString() == CLIPS_VIEWER_CONFIG && classDef.superclass in fields },
    ).matchAllOrNull().orEmpty().map { it.originalMethod.definingClass }.distinct()
    val type = loggers.singleOrNull()
        ?: throw PatchException("$PATCH: expected one class made with $CLIPS_VIEWER_CONFIG extending the type of a final field of $player, found ${loggers.size}: $loggers")
    val base = classDefBy(type).superclass!!
    val field = fields.getValue(base).singleOrNull()
        ?: throw PatchException("$PATCH: $player has more than one final field of $base, the Reels viewer's video logger's type")
    return ReelsLogger(field, type)
}

/**
 * Adds the copy of [click] that takes the click event as a second parameter, and has the lambda's
 * invoke call it with both. The event is the copy's last register, so every other register keeps its
 * number. `this` and the event are invoke's last two registers.
 */
private fun BytecodePatchContext.takingTheEvent(click: Method, outlined: OutlinedClick): MutableMethod {
    val body = click.implementation!!
    val copy = ImmutableMethod(
        click.definingClass, PLAY_BUTTON_CLICK, click.parameters + ImmutableMethodParameter(OBJECT, null, null), click.returnType,
        AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, null, null,
        ImmutableMethodImplementation(body.registerCount + 1, body.instructions, body.tryBlocks, null),
    ).toMutable()
    mutableClassDefBy(click.definingClass).methods.add(copy)
    mutable(outlined.caller).replaceInstruction(outlined.at, "invoke-static/range { p0 .. p1 }, $copy")
    return copy
}

/**
 * Where the lambda's invoke(Object) calls [click], a static handed the lambda alone: the one call of
 * it in the app, with the lambda and the event still in their own registers.
 */
private fun BytecodePatchContext.outlinedFrom(click: Method): OutlinedClick {
    val where = "${click.definingClass}->${click.name}, the play button's click,"
    val calls = methodsCalling(click.definingClass, click.name).flatMap { caller ->
        val code = caller.code()
        code.indices.filter { at ->
            code[at].methodReference()?.let {
                it.definingClass == click.definingClass && it.name == click.name && it.returnType == click.returnType &&
                    it.parameterTypes.map(Any::toString) == click.parameterTypes.map(Any::toString)
            } == true
        }.map { caller to it }
    }
    val (caller, at) = calls.singleOrNull() ?: throw PatchException("$PATCH: $where is called ${calls.size} times, expected once")
    val lambda = caller.definingClass == click.definingClass && !AccessFlags.STATIC.isSet(caller.accessFlags) &&
        caller.returnType == OBJECT && caller.parameterTypes.map(Any::toString) == listOf(OBJECT)
    val call = caller.code()[at]
    if (!lambda || call.opcode != Opcode.INVOKE_STATIC && call.opcode != Opcode.INVOKE_STATIC_RANGE ||
        call.argumentRegisters() != listOf(caller.localRegisterCount())
    ) {
        throw PatchException("$PATCH: $where isn't handed the lambda alone by its own invoke(Object), but called by ${caller.definingClass}->${caller.name}")
    }
    caller.requireThisIntact(PATCH, listOf(at))
    caller.requireParameterIntact(PATCH, 0, listOf(at))
    return OutlinedClick(caller, at)
}

/**
 * The feed's Litho play button's click. The view-based button's binders hold [PLAY_BUTTON_BINDER],
 * and the one enum every binder takes is the button's state. The Litho button is the one class
 * holding that state and a Function0, the video's start, and its click is the one method reading that
 * Function0, an invoke(Object) taking the click event, which hands it to a static (Context, *,
 * UserSession, Function0) that asks about mobile data before it starts the video. 459 dropped that
 * ask, and the click runs the start it read itself (0P23.invoke on 386513489, the merged static void
 * 0D79.A0J, which takes the event first, on 386513440). 460's armeabi-v7a build outlines the click
 * into a static (Object lambda) that its invoke calls once and hands no event (0B4G.A01 from
 * 0B4G.invoke on 386614098), so the hook goes into a copy taking the event too. The click must read
 * the start once and make that one call, or that run, with the start it read, so the hook is sure
 * to go with the button's own start. The event must still be in its own register at that call,
 * where the hook reads it.
 */
internal fun BytecodePatchContext.findPlayButtonClick(): PlayButtonClick {
    val binders = mutableListOf<Method>()
    classesHolding(PLAY_BUTTON_BINDER).forEach { classDef -> classDef.methods.filterTo(binders) { PLAY_BUTTON_BINDER in it.strings() } }
    if (binders.isEmpty()) throw PatchException("$PATCH: no method holds \"$PLAY_BUTTON_BINDER\"")
    val shared = binders.map { binder -> binder.parameterTypes.map(Any::toString).toSet() }.reduce { all, next -> all intersect next }
    val states = shared.filter { classDefByOrNull(it)?.superclass == ENUM }
    val state = states.singleOrNull()
        ?: throw PatchException("$PATCH: the ${binders.size} play button binders share ${states.size} enum parameters, expected one, the button's state")

    val buttons = mutableListOf<ClassDef>()
    classDefForEach { classDef ->
        val types = classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type }
        if (state in types && FUNCTION0 in types) buttons += classDef
    }
    val button = buttons.singleOrNull()
        ?: throw PatchException("$PATCH: expected one class holding a play button state $state and a Function0, found ${buttons.size}")
    // 460's button also holds a pause, given only where it may show one while the video plays, so its own
    // render asks whether there is one (05Pi.A04 on 386614099). The start, A03, the render never reads.
    val runs = button.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FUNCTION0 }
    val asked = button.methods.flatMap { it.code() }.filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.fieldReference() }
        .filter { it.definingClass == button.type }.map { it.name }.toSet()
    val start = runs.singleOrNull() ?: runs.filter { it.name !in asked }.singleOrNull()
        ?: throw PatchException("$PATCH: ${button.type}, the Litho play button, holds more than one Function0")

    val clicks = mutableListOf<Method>()
    val reading = classesAccessing(button.type, start.name, Opcode.IGET_OBJECT).mapTo(HashSet()) { it.type }
    classDefForEach { classDef ->
        if (classDef.type !in reading) return@classDefForEach
        classDef.methods.filterTo(clicks) { method ->
            method.code().any { instruction ->
                instruction.opcode == Opcode.IGET_OBJECT && instruction.fieldReference()?.let {
                    it.definingClass == button.type && it.name == start.name && it.type == FUNCTION0
                } == true
            }
        }
    }
    val click = clicks.singleOrNull()
        ?: throw PatchException("$PATCH: expected one method reading ${button.type}->${start.name}, the play button's start, found ${clicks.size}")
    // 449 keeps the click in its own lambda's invoke(Object). 450's Redex merges lambdas into one
    // static (int case, Object lambda, Object event) method switching on the case. 459's x86 build
    // merges them into a static void (Object event, lambda, int case) the lambda's invoke calls. An
    // outlined one, handed the lambda alone, gets the event as its second parameter in the copy.
    val static = AccessFlags.STATIC.isSet(click.accessFlags)
    val parameters = click.parameterTypes.map(Any::toString)
    val event = when {
        !static && click.returnType == OBJECT && parameters == listOf(OBJECT) -> 0
        static && click.returnType == OBJECT && parameters == listOf("I", OBJECT, OBJECT) -> 2
        static && click.returnType == "V" && parameters == listOf(OBJECT, click.definingClass, "I") -> 0
        static && click.returnType == OBJECT && parameters == listOf(OBJECT) -> 1
        else -> throw PatchException(
            "$PATCH: ${click.definingClass}->${click.name}, the play button's click, isn't an instance Object invoke(Object), " +
                "a merged static Object (int, Object, Object), a merged static void (Object, ${click.definingClass}, int) or an outlined static Object (Object)",
        )
    }
    val code = click.code()
    val where = "${click.definingClass}->${click.name}, the play button's click,"
    val reads = code.indices.filter { index ->
        code[index].opcode == Opcode.IGET_OBJECT && code[index].fieldReference()?.let { it.definingClass == button.type && it.name == start.name } == true
    }
    val read = reads.singleOrNull() ?: throw PatchException("$PATCH: $where reads its start ${reads.size} times, expected once")
    fun handsOver(index: Int): Boolean {
        val reference = code[index].methodReference()
        return code[index].opcode == Opcode.INVOKE_STATIC && reference != null && reference.returnType == "V" &&
            reference.parameterTypes.map(Any::toString).let { it.size == 4 && it[0] == CONTEXT && it[2] == USER_SESSION && it[3] == FUNCTION0 }
    }
    val loaded = (code[read] as TwoRegisterInstruction).registerA
    // 459's click runs the start itself, with no data saver check in between.
    fun runs(index: Int): Boolean =
        (code[index].opcode == Opcode.INVOKE_INTERFACE || code[index].opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
            code[index].methodReference()?.toString() == FUNCTION0_RUN && code[index].argumentRegisters() == listOf(loaded)
    // A merged method's other cases make calls of their own, so the call is the first one after the read.
    val call = (read + 1 until code.size).firstOrNull { handsOver(it) || runs(it) }
        ?: throw PatchException("$PATCH: $where makes no static (Context, *, UserSession, Function0) call after reading its start, nor runs it")
    val run = runs(call)
    if (!static && !run && code.indices.count { handsOver(it) } != 1) {
        throw PatchException("$PATCH: $where makes more than one static (Context, *, UserSession, Function0) call")
    }
    (read + 1 until call).firstOrNull { code[it] is OffsetInstruction || !code[it].opcode.canContinue() }?.let {
        throw PatchException("$PATCH: $where can leave the way from its start to the call at instruction $it")
    }
    if (code[call].argumentRegisters().lastOrNull() != loaded) {
        throw PatchException("$PATCH: $where doesn't hand the start it read, v$loaded, to ${code[call].methodReference()}")
    }
    (read + 1 until call).firstOrNull { index ->
        val set = code[index] as? OneRegisterInstruction
        set != null && code[index].opcode.setsRegister() &&
            (set.registerA == loaded || code[index].opcode.setsWideRegister() && set.registerA + 1 == loaded)
    }?.let { throw PatchException("$PATCH: $where writes over its start, v$loaded, at instruction $it, before it hands it over") }
    val outlined = if (event < parameters.size) null else outlinedFrom(click)
    if (outlined == null) click.requireParameterIntact(PATCH, event, listOf(call))
    return PlayButtonClick(click, call, event, run, outlined)
}

private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

/**
 * The field of its own player that [this], playInternal, reads the IgGrootPlayer of [grootType]
 * from before it calls [play] on it. Every such read must be of the same field, from the player
 * playInternal was handed, since the hook reads it first thing.
 */
private fun Method.grootField(grootType: String, play: Method): FieldReference {
    val code = code()
    val reads = code.withIndex().filter { (_, instruction) ->
        instruction.opcode == Opcode.IGET_OBJECT && (instruction.fieldReference())?.let {
            it.definingClass == definingClass && it.type == grootType
        } == true
    }
    // p0, the player playInternal was handed up to 458 and the player itself from 459.
    val player = localRegisterCount()
    val fields = reads.map { it.value.fieldReference()!! }.distinctBy { "${it.definingClass}->${it.name}" }
    val field = fields.singleOrNull()
        ?: throw PatchException("$PATCH: $definingClass->$name reads ${fields.size} IgGrootPlayer fields of its player, expected one")
    if (reads.any { (it.value as TwoRegisterInstruction).registerB != player }) {
        throw PatchException("$PATCH: $definingClass->$name reads an IgGrootPlayer from something other than its player")
    }
    val plays = code.withIndex().filter { (_, instruction) ->
        instruction.methodReference()?.let {
            it.definingClass == grootType && it.name == play.name &&
                it.parameterTypes.map(Any::toString) == play.parameterTypes.map(Any::toString)
        } == true
    }
    if (plays.isEmpty()) throw PatchException("$PATCH: $definingClass->$name never plays its IgGrootPlayer")
    return field
}

private fun ClassDef.instanceMethods(filter: (Method) -> Boolean): List<Method> =
    methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.implementation != null && filter(it) }

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.strings(): Set<String> = code().mapNotNull { instruction ->
    if (instruction.opcode != Opcode.CONST_STRING && instruction.opcode != Opcode.CONST_STRING_JUMBO) null
    else ((instruction as ReferenceInstruction).reference as StringReference).string
}.toSet()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
